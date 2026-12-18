"""Regenerate the browser shader assets with Python 3 and naga-cli 31."""
import re
import subprocess
import sys
import tempfile
import textwrap
from pathlib import Path

here = Path(__file__).resolve().parent
desktop = here.parents[1] / "jvmMain/kotlin/com/isycat/ditto3d/viewport/GpuViewportShaders.kt"
out = here.parent / "resources/shaders"
out.mkdir(parents=True, exist_ok=True)
pattern = r'const val (\w+)\s*:\s*String\s*=\s*"""(.*?)"""'
sources = re.findall(pattern, desktop.read_text(encoding="utf-8"), re.S)
bloom = desktop.with_name("GpuBloomRenderer.kt").read_text(encoding="utf-8")
sources.extend(re.findall(r'val (EMISSIVE_VERT|EMISSIVE_FRAG|BLUR_FRAG|COMP_FRAG) = """(.*?)"""', bloom, re.S))
for name, raw in sources:
    source = textwrap.dedent(raw).strip()
    stage = "vert" if name.endswith("_VERT") else "frag"
    stem = name.lower().rsplit("_", 1)[0] + "." + stage
    # A DOM canvas presents upright. Undo the desktop Skia framebuffer inversion.
    source = source.replace("clip.y = -clip.y;", "").replace("if (gl_FrontFacing &&", "if (!gl_FrontFacing &&")
    source = source.replace("cross(dFdy(vWorldPos), dFdx(vWorldPos))", "cross(dFdx(vWorldPos), dFdy(vWorldPos))")
    if name == "MESH_FRAG":
        source = source.replace("uniform int uCameraOrtho;", "uniform float uOpacity;\nuniform int uCameraOrtho;")
        source = source.replace(", texAlpha);", ", texAlpha * uOpacity);").replace(", alpha);", ", alpha * uOpacity);")
    source = "\n".join(line.rstrip() for line in source.splitlines())
    gpu = source.replace("#version 330 core", "#version 450").replace("gl_VertexID", "gl_VertexIndex")
    if name == "GRID_VERT":
        # Camera.screenRay and the mesh vertex stage both use +Y at the top.
        gpu = gpu.replace("vNdc = vec2(p.x, -p.y);", "vNdc = p;")
    if name == "BACKDROP_VERT":
        gpu = gpu.replace("vUv = p * 0.5 + 0.5;", "vUv = p * vec2(0.5, -0.5) + 0.5;")
    if name == "MESH_FRAG":
        # WGSL requires derivatives before any per-fragment branches.
        gpu = gpu.replace("void main() {", """void main() {
            vec3 screenDx = dFdx(vWorldPos);
            vec3 screenDy = -dFdy(vWorldPos);
            vec2 uvDx = dFdx(vec2(vUv.x, 1.0-vUv.y));
            vec2 uvDy = dFdy(vec2(vUv.x, 1.0-vUv.y));""")
        gpu = gpu.replace("cross(dFdx(vWorldPos), dFdy(vWorldPos))", "cross(screenDx, screenDy)")
        gpu = gpu.replace("vec3 pos, vec2 duv1", "vec3 dp1, vec3 dp2, vec2 duv1")
        gpu = gpu.replace("vec3 dp1 = dFdx(pos);", "").replace("vec3 dp2 = dFdy(pos);", "")
        gpu = gpu.replace("perturbNormal(n, vWorldPos, duv1, duv2", "perturbNormal(n, screenDx, screenDy, duv1, -duv2")
        gpu = gpu.replace("dFdx(uvFlipped)", "uvDx").replace("dFdy(uvFlipped)", "uvDy")
        gpu = re.sub(r"texture\((\w+), uv\)", r"textureGrad(\1, uv, uvDx, uvDy)", gpu)
    gpu = re.sub(r"(gl_Position = [^;]+;)", r"\1\n gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;", gpu)
    for qualifier in ("in", "out"):
        location = iter(range(32))
        gpu = re.sub(rf"^{qualifier} ", lambda m: f"layout(location={next(location)}) " + m[0], gpu, flags=re.M)
    fields = re.findall(r"^uniform (?!sampler)(\w+ \w+);", gpu, re.M)
    gpu = re.sub(r"^uniform (?!sampler)\w+ \w+;", "", gpu, flags=re.M)
    if fields:
        block = "layout(std140,set=0,binding=%d) uniform Params { %s; };" % (0 if stage == "vert" else 1, "; ".join(fields))
        gpu = gpu.replace("#version 450", "#version 450\n" + block)
    for i, tex in enumerate(re.findall(r"uniform sampler2D (\w+);", gpu)):
        # Binding 6 stays reserved for the shared sampler so bloom and 5-map mesh shaders stay compatible.
        binding = 2 + i + (1 if i >= 4 else 0)
        gpu = gpu.replace(f"uniform sampler2D {tex};", f"layout(set=0,binding={binding}) uniform texture2D {tex}Image;")
        gpu = re.sub(rf"(texture(?:Grad)?\(){tex},", rf"\1sampler2D({tex}Image, texSampler),", gpu)
    if "texSampler" in gpu:
        gpu = gpu.replace("#version 450", "#version 450\nlayout(set=0,binding=6) uniform sampler texSampler;")
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / stem
        path.write_text(gpu, encoding="utf-8")
        subprocess.run([sys.argv[1], "--input-kind", "glsl", "--shader-stage", stage, str(path), str(out / (stem + ".wgsl"))], check=True)
