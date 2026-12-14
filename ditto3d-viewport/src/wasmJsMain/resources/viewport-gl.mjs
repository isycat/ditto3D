import {
    shapes,
    shader
} from "./viewport-layout.mjs";
import {
    glBloom
} from "./bloom-gl.mjs";
export async function createGl(canvas) {
    const gl = canvas.getContext("webgl2", {
        alpha: false,
        antialias: true
    });
    if (!gl) throw Error("WebGL2 unavailable");
    const programs = {};
    for (const name of [...Object.keys(shapes), "emissive", "blur", "comp"]) {
        const program = gl.createProgram();
        for (const [stage, type] of [
                ["vert", gl.VERTEX_SHADER],
                ["frag", gl.FRAGMENT_SHADER]
            ]) {
            const module = gl.createShader(type);
            const source = stage === "vert" && ["blur", "comp"].includes(name) ? "backdrop" : name;
            gl.shaderSource(module, await shader(source + "." + stage));
            gl.compileShader(module);
            if (!gl.getShaderParameter(module, gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(module));
            gl.attachShader(program, module);
            gl.deleteShader(module);
        }
        gl.linkProgram(program);
        if (!gl.getProgramParameter(program, gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(program));
        programs[name] = {
            program,
            uniforms: Object.fromEntries(Array.from({
                length: gl.getProgramParameter(program, gl.ACTIVE_UNIFORMS)
            }, (_, i) => {
                const {
                    name
                } = gl.getActiveUniform(program, i);
                return [name, gl.getUniformLocation(program, name)];
            }))
        };
    }
    const buffers = new Set(),
        arrays = new Set(),
        textures = new Set();
    const names = ["BaseColor", "Aorm", "Emissive", "Normal"];
    const bloom = glBloom(gl, canvas, programs);

    function buffer(target, data) {
        const b = gl.createBuffer();
        buffers.add(b);
        gl.bindBuffer(target, b);
        gl.bufferData(target, data, gl.STATIC_DRAW);
        return b;
    }
    return {
        name: "WebGL2",
        geometry(name, data, indices) {
            const vao = gl.createVertexArray();
            arrays.add(vao);
            gl.bindVertexArray(vao);
            const vertex = buffer(gl.ARRAY_BUFFER, data);
            const {
                attrs,
                stride
            } = shapes[name];
            attrs.forEach(([format, offset], i) => {
                const size = Number(format.split("x")[1] || 1);
                const type = format.startsWith("float") ? gl.FLOAT : format === "snorm16x2" ? gl.SHORT : gl
                    .UNSIGNED_BYTE;
                gl.enableVertexAttribArray(i);
                gl.vertexAttribPointer(i, size, type, type !== gl.FLOAT, stride, offset);
            });
            const index = indices && buffer(gl.ELEMENT_ARRAY_BUFFER, indices);
            return {
                name,
                vao,
                vertex,
                index,
                indexed: !!indices,
                count: indices ? indices.byteLength / 4 : data.byteLength / stride
            };
        },
        replace(previous, current) {
            current.maps = previous.maps;
            for (const b of [previous.vertex, previous.index])
                if (buffers.delete(b)) gl.deleteBuffer(b);
            arrays.delete(previous.vao);
            gl.deleteVertexArray(previous.vao);
        },
        begin() {
            gl.viewport(0, 0, canvas.width, canvas.height);
            gl.enable(gl.DEPTH_TEST);
            gl.depthMask(true);
            gl.colorMask(true, true, true, true);
            gl.clearColor(.15, .16, .18, 1);
            gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
        },
        texture(batch, slot, width, height, rgba) {
            batch.maps ??= [];
            const tex = batch.maps[slot] ?? gl.createTexture();
            textures.add(tex);
            batch.maps[slot] = tex;
            gl.bindTexture(gl.TEXTURE_2D, tex);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
            gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
            gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA8, width, height, 0, gl.RGBA, gl.UNSIGNED_BYTE, rgba);
        },
        draw(batch, frame, depth) {
            const {
                program,
                uniforms: u
            } = programs[batch.name];
            gl.useProgram(program);
            gl.bindVertexArray(batch.vao);
            gl.uniformMatrix4fv(u.uViewProj, false, frame.matrix);
            if (u.uViewportSize) gl.uniform2f(u.uViewportSize, canvas.width, canvas.height);
            if (u.uCameraViewDir) gl.uniform3fv(u.uCameraViewDir, frame.direction);
            if (u.uCameraOrtho) gl.uniform1i(u.uCameraOrtho, 1);
            if (u.uOpacity) gl.uniform1f(u.uOpacity, frame.opacity);
            if (batch.name === "mesh") {
                gl.uniform1i(u.uShadingMode, frame.xray ? 3 : 0);
                names.forEach((name, slot) => {
                    const tex = batch.maps?.[slot];
                    gl.uniform1i(u["uHas" + name], tex ? 1 : 0);
                    gl.uniform1i(u["u" + name + "Tex"], slot);
                    gl.activeTexture(gl.TEXTURE0 + slot);
                    gl.bindTexture(gl.TEXTURE_2D, tex || null);
                });
            }
            gl.colorMask(!depth, !depth, !depth, !depth);
            gl.depthMask(depth);
            gl.depthFunc(gl.LEQUAL);
            gl.enable(gl.BLEND);
            gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
            if (batch.indexed) gl.drawElements(gl.TRIANGLES, batch.count, gl.UNSIGNED_INT, 0);
            else gl.drawArrays(batch.name === "line" ? gl.LINES : gl.TRIANGLES, 0, batch.count);
        },
        end(frame, meshes) {
            gl.colorMask(true, true, true, true);
            if (meshes) bloom.draw(frame, meshes);
        },
        dispose() {
            bloom.dispose();
            for (const t of textures) gl.deleteTexture(t);
            for (const vao of arrays) gl.deleteVertexArray(vao);
            for (const b of buffers) gl.deleteBuffer(b);
            for (const p of Object.values(programs)) gl.deleteProgram(p.program);
        }
    };
}
