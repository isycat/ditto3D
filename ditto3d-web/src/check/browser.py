"""Exercise a served ditto3D site using Chromium and websocket-client. No browser profile is reused."""

import argparse
import base64
import hashlib
import json
import tempfile
import time
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

import websocket

from browser_process import browser_tree


def until(read, description, seconds=30):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        value = read()
        if value:
            return value
        time.sleep(0.1)
    raise AssertionError(description)


class Page:
    def __init__(self, socket):
        self.socket = socket
        self.sequence = 0
        self.choosers = []

    def call(self, method, **params):
        self.sequence += 1
        self.socket.send(json.dumps(dict(id=self.sequence, method=method, params=params)))
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            message = json.loads(self.socket.recv())
            if message.get("id") == self.sequence:
                if "error" in message:
                    raise RuntimeError(message["error"])
                return message["result"]
            event = message.get("method")
            data = message.get("params", {})
            if event == "Page.fileChooserOpened":
                self.choosers.append(data["backendNodeId"])
            if event == "Runtime.exceptionThrown" or (event == "Runtime.consoleAPICalled" and data["type"] == "error"):
                raise RuntimeError(data)
            if event == "Network.responseReceived" and data["response"]["status"] >= 400:
                raise RuntimeError(data["response"]["url"])
        raise TimeoutError(method)

    def evaluate(self, expression):
        result = self.call("Runtime.evaluate", expression=expression, returnByValue=True)
        if "exceptionDetails" in result:
            raise RuntimeError(result["exceptionDetails"])
        return result["result"].get("value")

    def click(self, x, y):
        for event in ("mousePressed", "mouseReleased"):
            self.call("Input.dispatchMouseEvent", type=event, x=x, y=y, button="left", clickCount=1)

    def tap(self, x, y):
        self.finger("touchStart", x, y)
        self.finger("touchEnd")

    def finger(self, event, *at, second=None):
        points = [dict(x=at[0], y=at[1], id=0)] if at else []
        if second:
            points.append(dict(x=second[0], y=second[1], id=1))
        self.call("Input.dispatchTouchEvent", type=event, touchPoints=points)

    def pen(self, event, x, y, force=0.0):
        held = event != "mouseReleased" and force > 0
        self.call("Input.dispatchMouseEvent", type=event, x=x, y=y, button="none" if event == "mouseMoved" and not held else "left",
                  buttons=int(held), clickCount=int(event != "mouseMoved"), force=force, pointerType="pen")

    def shortcut(self, letter, modifiers=2):
        for event in ("keyDown", "keyUp"):
            self.call("Input.dispatchKeyEvent", type=event, key=letter, code="Key" + letter.upper(),
                      windowsVirtualKeyCode=ord(letter.upper()), modifiers=modifiers)

    def file_chooser(self):
        def opened():
            self.evaluate("0")
            return self.choosers.pop(0) if self.choosers else None
        return until(opened, "Open did not invoke the browser file chooser")

    def meshes(self):
        return self.evaluate("Number(document.querySelector('canvas[style*=fixed]')?.dataset.meshCount ?? -1)")

    def center_clip(self):
        return self.evaluate("""(() => {
            const r = document.querySelector('canvas[style*=fixed]').getBoundingClientRect();
            return {x: Math.floor(r.x + r.width / 2) - 48, y: Math.floor(r.y + r.height / 2) - 48,
                    width: 96, height: 96, scale: 1};
        })()""")

    def center_pixels(self):
        clip = self.center_clip()
        pixels = base64.b64decode(self.call("Page.captureScreenshot", clip=clip)["data"])
        return hashlib.sha256(pixels).digest()

    def sculpt_pixels(self):
        # Sample the sphere well inside its silhouette, including the stroke's soft edge.
        clip = self.center_clip()
        clip.update(x=clip["x"] - 52, y=clip["y"] - 52, width=200, height=200)
        return base64.b64decode(self.sample_pixels(clip, """
            let result = '';
            for (let i = 0; i < pixels.length; i += 4) result += String.fromCharCode(pixels[i + 1]);
            return btoa(result);
        """))

    def painted_uv_visible(self):
        # Inside the left UV tile, require cut boundaries, the neutral fill and the light purple brush stroke.
        return self.sample_pixels(dict(x=265, y=135, width=450, height=450, scale=1), """
            let cuts = 0, fill = 0, stroke = 0;
            for (let i = 0; i < pixels.length; i += 4) {
                const r = pixels[i], g = pixels[i + 1], b = pixels[i + 2];
                if (r > 225 && g < 165 && b < 110) cuts++;
                if (Math.abs(r - 181) < 6 && Math.abs(g - 183) < 6 && Math.abs(b - 189) < 6) fill++;
                if (r > 200 && g > 198 && b > 225 && b > r + 8) stroke++;
            }
            return cuts > 500 && fill > 20000 && stroke > 200;
        """)

    def sample_pixels(self, clip, sample):
        png = self.call("Page.captureScreenshot", clip=clip)["data"]
        expression = """(async () => {
            const image = new Image();
            image.src = 'data:image/png;base64,%s';
            await image.decode();
            const ctx = new OffscreenCanvas(image.width, image.height).getContext('2d');
            ctx.drawImage(image, 0, 0);
            const pixels = ctx.getImageData(0, 0, image.width, image.height).data;
            %s
        })()""" % (png, sample)
        reply = self.call("Runtime.evaluate", expression=expression, awaitPromise=True, returnByValue=True)
        if "exceptionDetails" in reply:
            raise RuntimeError(reply["exceptionDetails"])
        return reply["result"]["value"]

    def has_viewport(self):
        return self.evaluate("!!document.querySelector('canvas[style*=fixed]')")


def check(page, url, work, mask_only=False, modifiers_only=False, nodes_only=False, three_mf=False, openpbr_only=False,
          touch_only=False):
    for domain in ("Page", "DOM", "Runtime", "Network"):
        page.call(domain + ".enable")
    page.call("Page.setInterceptFileChooserDialog", enabled=True)
    # A fixed CSS viewport keeps these clicks on the actual Compose controls across desktop scale factors.
    page.call("Emulation.setDeviceMetricsOverride", width=1330, height=678, deviceScaleFactor=1, mobile=False)
    page.call("Page.navigate", url=url)
    if openpbr_only:
        until(lambda: page.evaluate("document.readyState === 'complete'"), "Page did not load")
        check_openpbr_webgpu(page)
        script = Path(__file__).with_name("streaming.mjs").read_text(encoding="utf-8")
        reply = page.call("Runtime.evaluate", expression=script, awaitPromise=True, returnByValue=True)
        if "exceptionDetails" in reply:
            raise RuntimeError(reply["exceptionDetails"])
        print("WebGPU sparse uploads", reply["result"]["value"])
        return
    until(lambda: page.evaluate("[...document.querySelectorAll('*')].some(e=>e.shadowRoot?.querySelector('canvas'))"),
          "Compose did not start")
    time.sleep(1)
    assert not page.has_viewport(), "A document opened on startup"
    if touch_only:
        check_touch(page)
        return
    page.click(530, 338)
    page.file_chooser()
    assert ".ditto3d" in page.evaluate("document.querySelector('input[type=file]').accept")
    page.evaluate("document.querySelector('input[type=file]').dispatchEvent(new Event('cancel'))")
    assert not page.has_viewport(), "Cancellation opened a document"
    page.click(530, 202)
    until(page.has_viewport, "Home > New scene did not open the WebGPU viewport")
    until(lambda: page.meshes() == 1, "The startup mesh was not presented")
    time.sleep(0.5)
    if mask_only:
        check_sculpt_mask(page)
        return
    if modifiers_only:
        check_modifiers(page)
        return
    if nodes_only:
        check_nodes(page)
        return
    if three_mf:
        check_paint(page, work, export_3mf=True)
        return
    sphere = page.center_pixels()
    for event in ("keyDown", "keyUp"):
        page.call("Input.dispatchKeyEvent", type=event, key="Delete", code="Delete", windowsVirtualKeyCode=46)
    until(lambda: page.meshes() == 0, "Delete did not remove the mesh")
    until(lambda: page.center_pixels() != sphere, "Delete did not change the presented pixels")
    page.shortcut("z")
    until(lambda: page.meshes() == 1, "Undo did not restore the mesh")
    until(lambda: page.center_pixels() == sphere, "Undo did not restore the rendered sphere")
    page.shortcut("y")
    until(lambda: page.meshes() == 0, "Redo did not remove the mesh")
    page.shortcut("z")
    until(lambda: page.meshes() == 1, "Undo did not restore the mesh before save")
    saved = save_scene(page, work, "downloads")
    data = saved.read_bytes()
    assert data.startswith(b"D3D1\0\0\0\0") and len(data) > 1024, "Expected a native scene containing the startup mesh"
    reopen_scene(page, saved)
    second = save_scene(page, work, "reopened")
    assert second.read_bytes() == data, "The native scene changed when reopened and saved"
    check_paint(page, work)


def check_touch(page):
    page.call("Emulation.setTouchEmulationEnabled", enabled=True, maxTouchPoints=2)
    page.tap(530, 202)
    until(page.has_viewport, "A finger's tap on Home > New scene did not open the viewport")
    until(lambda: page.meshes() == 1, "The startup mesh was not presented")
    time.sleep(0.5)
    clip = page.center_clip()
    x, y = clip["x"] + 48, clip["y"] + 48

    def view():
        # Below the sphere, where the grid shows every turn of the view.
        return page.call("Page.captureScreenshot", clip=dict(x=x - 200, y=y + 120, width=400, height=80, scale=1))["data"]

    page.tap(587, 66)  # Sculpt, where a drag beside the mesh turns the view
    time.sleep(0.5)
    before = view()
    page.finger("touchStart", x - 200, y - 150)
    # Straight down, which a browser takes for a scroll of the page unless told not to.
    for step in range(1, 13):
        page.finger("touchMove", x - 200, y - 150 + step * 10)
        time.sleep(0.03)
    page.finger("touchEnd")
    until(lambda: view() != before, "A finger's drag did not turn the view")
    # A second finger set down and lifted beside the first leaves the first one's drag going.
    page.finger("touchStart", x - 200, y - 150)
    page.finger("touchStart", x - 200, y - 150, second=(x + 200, y - 150))
    page.finger("touchMove", x - 200, y - 150)  # Only the second is lifted
    before = view()
    for step in range(1, 13):
        page.finger("touchMove", x - 200 + step * 10, y - 150)
        time.sleep(0.03)
    page.finger("touchEnd")
    until(lambda: view() != before, "A second finger ended the first one's drag")

    def pen_click(at_x, at_y):
        # The pen hovers before it presses, as a real one does.
        for dx in range(-60, 1, 20):
            page.pen("mouseMoved", at_x + dx, at_y)
        page.pen("mousePressed", at_x, at_y, force=0.5)
        page.pen("mouseReleased", at_x, at_y)
        time.sleep(0.5)

    def stroke(force):
        page.pen("mouseMoved", x - 45, y)
        page.pen("mousePressed", x - 40, y, force=force)
        # Until the scene worker says the press is on the mesh, a drag turns the view instead of painting.
        time.sleep(0.5)
        for dx in range(-35, 45, 5):
            page.pen("mouseMoved", x + dx, y, force=force)
            time.sleep(0.08)
        page.pen("mouseReleased", x + 40, y)
        page.pen("mouseMoved", x + 260, y + 140)
        time.sleep(1)
        return page.sculpt_pixels()

    pen_click(643, 66)  # Paint
    time.sleep(1.5)
    page.pen("mouseMoved", x + 260, y + 140)
    time.sleep(0.5)
    bare = page.sculpt_pixels()

    def painted(pixels):
        return sum(abs(a - b) > 5 for a, b in zip(bare, pixels, strict=True))

    light = painted(stroke(0.1))
    assert light > 100, "A light pen stroke did not paint"
    page.shortcut("z")
    until(lambda: page.sculpt_pixels() == bare, "Undo did not remove the pen stroke")
    firm = painted(stroke(1.0))
    assert firm > light * 1.5, f"A firm pen stroke painted no wider than a light one: {firm}, {light}"
    print(f"Pen strokes, light and firm, painted {light} and {firm} pixels")


def check_nodes(page):
    # Clear the startup sphere so it cannot hide changes to the generated surface.
    for event in ("keyDown", "keyUp"):
        page.call("Input.dispatchKeyEvent", type=event, key="Delete", code="Delete", windowsVirtualKeyCode=46)
    until(lambda: page.meshes() == 0, "Delete did not clear the scene")
    page.click(790, 67)
    until(lambda: page.has_viewport() and page.center_clip()["x"] > 800, "Nodes did not split the viewport")
    time.sleep(.5)

    def preset(y):
        page.click(269, 105)
        time.sleep(.4)
        page.click(319, y)
        time.sleep(.5)

    preset(146)  # Noise Asteroid
    until(lambda: page.meshes() == 1, "Noise Asteroid did not generate a mesh")
    asteroid = page.center_pixels()
    page.click(371, 650)  # Along Normal
    until(lambda: page.center_pixels() != asteroid, "Noise parameter did not update the mesh")
    assert page.meshes() == 1, "Parameter change duplicated the output"
    page.click(371, 650)
    until(lambda: page.center_pixels() == asteroid, "Restoring the parameter changed the output")
    preset(176)  # Helix Pipe
    until(lambda: page.center_pixels() != asteroid, "Helix Pipe did not replace the asteroid")
    assert page.meshes() == 1, "Preset change duplicated the output"


def check_modifiers(page):
    page.click(865, 68)  # Add
    time.sleep(.4)
    page.click(871, 105)  # Cube
    until(lambda: page.meshes() == 2, "Cube was not added")
    time.sleep(.5)
    page.click(1017, 106)  # Collapse Transform to keep modifier controls visible
    time.sleep(.5)
    cube = page.center_pixels()
    page.click(1160, 175)
    time.sleep(.5)
    page.click(1090, 19)  # Subdivision Surface
    until(lambda: page.center_pixels() != cube, "Subdivision did not change the rendered cube")
    time.sleep(.5)
    subdivided = page.center_pixels()
    assert subdivided != cube, "Subdivision did not persist"
    page.click(1029, 207)  # Visibility
    until(lambda: page.center_pixels() == cube, "Hiding Subdivision did not restore the cube")
    page.click(1029, 207)
    until(lambda: page.center_pixels() == subdivided, "Showing Subdivision did not restore the preview")
    page.click(1295, 207)  # Remove
    until(lambda: page.center_pixels() == cube, "Removing Subdivision did not restore the cube")


def check_sculpt_mask(page):
    page.click(587, 66)
    time.sleep(0.5)
    page.shortcut("m", modifiers=0)
    time.sleep(0.5)
    clip = page.center_clip()
    x, y = clip["x"] + 48, clip["y"] + 48

    def stroke():
        page.call("Input.dispatchMouseEvent", type="mouseMoved", x=x - 26, y=y)
        page.call("Input.dispatchMouseEvent", type="mousePressed", x=x - 26, y=y,
                  button="left", buttons=1, clickCount=1)
        for dx in range(-23, 27, 3):
            page.call("Input.dispatchMouseEvent", type="mouseMoved", x=x + dx, y=y, button="left", buttons=1)
            time.sleep(0.07)
        page.call("Input.dispatchMouseEvent", type="mouseReleased", x=x + 26, y=y, button="left", clickCount=1)
        page.call("Input.dispatchMouseEvent", type="mouseMoved", x=x + 260, y=y + 140)
        time.sleep(0.6)

    bare = page.sculpt_pixels()

    def coverage(pixels):
        # A mask can only darken clay. A white rim would raise the edge above its unmasked value.
        delta = [a - b for a, b in zip(bare, pixels, strict=True)]
        assert min(delta) >= -2, "Sculpt mask produced a bright halo"
        return sum(d > 5 for d in delta)

    stroke()
    painted = page.sculpt_pixels()
    area = coverage(painted)
    assert area > 100, "Mask stroke did not darken the sphere"
    page.shortcut("m", modifiers=3)
    until(lambda: page.sculpt_pixels() == bare, "Ctrl+Alt+M did not hide the mask")
    page.shortcut("m", modifiers=3)
    until(lambda: page.sculpt_pixels() == painted, "Ctrl+Alt+M did not preserve the mask")
    page.click(1087, 506)  # Grow
    grown = until(lambda: (n if (n := coverage(page.sculpt_pixels())) > area else None),
                  "Grow did not expand the mask")
    page.click(1236, 506)  # Shrink
    shrunk = until(lambda: (n if 0 < (n := coverage(page.sculpt_pixels())) < grown else None),
                   "Shrink did not contract the mask")
    page.shortcut("x", modifiers=0)
    stroke()
    erased = coverage(page.sculpt_pixels())
    assert erased < shrunk, "X did not switch to erasing"
    print(f"Sculpt Mask pixels during paint, grow, shrink and erase: {area}, {grown}, {shrunk}, {erased}")


def save_scene(page, work, name):
    destination = work / name
    destination.mkdir()
    page.call("Browser.setDownloadBehavior", behavior="allow", downloadPath=str(destination))
    page.shortcut("s")
    return until(lambda: next(destination.glob("*.ditto3d"), None), "Save did not download the scene")


def reopen_scene(page, saved):
    page.shortcut("w")
    until(lambda: not page.has_viewport(), "The saved document did not close")
    time.sleep(0.5)
    page.shortcut("o")
    page.call("DOM.setFileInputFiles", files=[str(saved)], backendNodeId=page.file_chooser())
    until(lambda: page.meshes() == 1, "Opening the downloaded scene did not restore the viewport")
    time.sleep(0.5)


def check_three_mf(page, work):
    destination = work / "filaments"
    destination.mkdir()
    page.call("Browser.setDownloadBehavior", behavior="allow", downloadPath=str(destination))
    page.click(1222, 418)  # Layers > Export
    time.sleep(.5)
    page.click(1100, 319)  # Bambu AMS, 4 colors
    saved = until(lambda: next(destination.glob("*.3mf"), None), "Painted 3MF did not download")
    with zipfile.ZipFile(saved) as archive:
        assert archive.testzip() is None
        palette = json.loads(archive.read("Metadata/project_settings.config"))["filament_colour"]
        ET.fromstring(archive.read("Metadata/model_settings.config"))
        root = ET.fromstring(archive.read("3D/3dmodel.model"))
        assert root.get("unit") == "millimeter"
        obj = ET.fromstring(archive.read("3D/Objects/object_1.model"))
        colors = [c.get("color")[:7].upper() for c in obj.findall(".//{*}colorgroup/{*}color")]
        assert 2 <= len(colors) <= 4 and colors == [c[:7].upper() for c in palette], palette
        triangles = obj.findall(".//{*}triangle")
        slots = {int(t.attrib["p1"]) for t in triangles}
        assert slots == set(range(len(colors))), slots
        assert all(t.get("paint_color") == (None, "8", "0C", "1C")[int(t.attrib["p1"])] for t in triangles)
        print(saved.name, len(triangles), "triangles", colors)


def check_paint(page, work, export_3mf=False):
    def paint_mode():
        page.shortcut("p", modifiers=0)
        time.sleep(2)
        page.call("Input.dispatchMouseEvent", type="mouseMoved", x=x + 120, y=y)
        time.sleep(0.5)

    def stroke(offset):
        def mouse(event, dx):
            page.call("Input.dispatchMouseEvent", type=event, x=x + dx, y=y + offset, button="left",
                      buttons=0 if event == "mouseReleased" else 1, clickCount=1)
        mouse("mousePressed", -40)
        for dx in range(-35, 45, 5):
            mouse("mouseMoved", dx)
            time.sleep(0.08)
        mouse("mouseReleased", 40)
        # Keep the brush cursor outside the sampled pixels.
        page.call("Input.dispatchMouseEvent", type="mouseMoved", x=x + 120, y=y)
        time.sleep(0.5)

    clip = page.center_clip()
    x, y = clip["x"] + 48, clip["y"] + 48
    paint_mode()
    stroke(0)
    if export_3mf:
        check_three_mf(page, work)
        return
    painted = page.center_pixels()
    page.shortcut("z")
    until(lambda: page.center_pixels() != painted, "Undo did not remove the stroke")
    page.shortcut("y")
    until(lambda: page.center_pixels() == painted, "Redo did not redraw the stroke")
    # Edit hides the brush outline, which otherwise remains at the end of the last stroke.
    page.click(532, 66)
    time.sleep(0.5)
    surface = page.center_pixels()
    saved = save_scene(page, work, "painted")
    data = saved.read_bytes()
    assert b"DMPAINT1" in data and data.endswith(b"D3DPAINT"), "Missing paint stack"
    header = data.index(b"DMPAINT1") + 8
    dimensions = [int.from_bytes(data[i:i + 4], "little") for i in (header, header + 4)]
    assert dimensions == [1024, 1024], f"Unexpected browser paint dimensions {dimensions}"
    reopen_scene(page, saved)
    page.click(532, 66)
    until(lambda: page.center_pixels() == surface, "Paint moved or disappeared on reopen")
    assert save_scene(page, work, "restored").read_bytes() == data, "Paint changed across saves"
    paint_mode()
    restored = page.center_pixels()
    stroke(30)
    until(lambda: page.center_pixels() != restored, "Restored paint could not be edited")
    page.click(532, 66)
    until(lambda: page.center_pixels() != surface, "New stroke did not change surface")
    assert save_scene(page, work, "edited").read_bytes() != data, "New stroke was not saved"
    page.click(694, 66)
    until(page.painted_uv_visible, "UV preview did not show the texture, paint stroke and UV cuts")


def check_openpbr_webgpu(page):
    """Exercise viewport-gpu.mjs and mesh.frag.wgsl directly on a sphere with Coat, Fuzz, Subsurface and fallback."""
    script = """(async () => {
        const { createGpu } = await import('./viewport-gpu.mjs');
        const size = 160;
        const canvas = document.createElement('canvas');
        canvas.width = size;
        canvas.height = size;
        document.body.innerHTML = '';
        document.body.appendChild(canvas);
        const gpu = await createGpu(canvas);
        if (!gpu) throw Error('WebGPU unavailable');

        function packOct(x, y, z) {
            const inv = 1 / (Math.abs(x) + Math.abs(y) + Math.abs(z) + 1e-8);
            let ox = x * inv, oz = z * inv;
            if (y < 0) {
                const sx = ox >= 0 ? 1 : -1, sz = oz >= 0 ? 1 : -1;
                const nx = (1 - Math.abs(oz)) * sx, nz = (1 - Math.abs(ox)) * sz;
                ox = nx; oz = nz;
            }
            return [Math.round(Math.max(-1, Math.min(1, ox)) * 32767), Math.round(Math.max(-1, Math.min(1, oz)) * 32767)];
        }
        function makeSphere(rings, segs, radius) {
            const verts = new ArrayBuffer((rings + 1) * (segs + 1) * 48);
            const dv = new DataView(verts);
            let off = 0;
            for (let r = 0; r <= rings; r++) {
                const v = r / rings, phi = v * Math.PI;
                for (let s = 0; s <= segs; s++) {
                    const u = s / segs, theta = u * Math.PI * 2;
                    const nx = Math.sin(phi) * Math.cos(theta);
                    const ny = Math.cos(phi);
                    const nz = Math.sin(phi) * Math.sin(theta);
                    dv.setFloat32(off + 0, nx * radius, true);
                    dv.setFloat32(off + 4, ny * radius, true);
                    dv.setFloat32(off + 8, nz * radius, true);
                    const [ox, oz] = packOct(nx, ny, nz);
                    dv.setInt16(off + 12, ox, true);
                    dv.setInt16(off + 14, oz, true);
                    dv.setUint8(off + 20, 180); dv.setUint8(off + 21, 180); dv.setUint8(off + 22, 180); dv.setUint8(off + 23, 255);
                    dv.setFloat32(off + 24, u, true);
                    dv.setFloat32(off + 28, v, true);
                    off += 48;
                }
            }
            const idx = [];
            const stride = segs + 1;
            for (let r = 0; r < rings; r++) {
                for (let s = 0; s < segs; s++) {
                    const a = r * stride + s, b = a + 1, c = a + stride, d = c + 1;
                    idx.push(a, b, c, b, d, c);
                }
            }
            return { verts, indices: new Uint32Array(idx).buffer };
        }
        function mul4(a, b) {
            const out = new Float32Array(16);
            for (let c = 0; c < 4; c++)
                for (let r = 0; r < 4; r++)
                    out[c * 4 + r] = a[r] * b[c * 4] + a[4 + r] * b[c * 4 + 1] + a[8 + r] * b[c * 4 + 2] + a[12 + r] * b[c * 4 + 3];
            return out;
        }
        function lookAtProj(eye) {
            const fLen = Math.hypot(eye[0], eye[1], eye[2]);
            const f = [-eye[0] / fLen, -eye[1] / fLen, -eye[2] / fLen];
            const rx = -f[2], ry = 0, rz = f[0], rLen = Math.hypot(rx, ry, rz);
            const r = [rx / rLen, 0, rz / rLen];
            const u = [r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0]];
            const view = new Float32Array([
                r[0], u[0], -f[0], 0,
                r[1], u[1], -f[1], 0,
                r[2], u[2], -f[2], 0,
                -(r[0]*eye[0]+r[1]*eye[1]+r[2]*eye[2]),
                -(u[0]*eye[0]+u[1]*eye[1]+u[2]*eye[2]),
                f[0]*eye[0]+f[1]*eye[1]+f[2]*eye[2], 1,
            ]);
            const fov = 45 * Math.PI / 180, t = 1 / Math.tan(fov / 2), near = 0.1, far = 100;
            const proj = new Float32Array([
                t, 0, 0, 0,
                0, t, 0, 0,
                0, 0, (far + near) / (near - far), -1,
                0, 0, (2 * far * near) / (near - far), 0,
            ]);
            return { matrix: mul4(proj, view), dir: [-f[0], -f[1], -f[2]] };
        }
        const eye = [0.0, 0.75, 2.75];
        const { matrix, dir } = lookAtProj(eye);
        const frame = {
            background: [0.0, 0.0, 0.0, 1.0],
            matrix, direction: dir, eye, orthographic: false,
            opacity: 1, solo: 0, shading: 0, width: size, height: size,
        };
        const { verts, indices } = makeSphere(32, 48, 1.15);
        const batch = gpu.geometry('mesh', verts, indices);
        const solid = (r, g, b, a) => {
            const arr = new Uint8Array(4 * 4 * 4);
            for (let i = 0; i < 16; i++) { arr[i*4]=r; arr[i*4+1]=g; arr[i*4+2]=b; arr[i*4+3]=a; }
            return arr;
        };
        const read2d = new OffscreenCanvas(size, size).getContext('2d', { willReadFrequently: true });
        async function renderCase(baseRgba, aormRgba, openPbrRgba) {
            gpu.texture(batch, 0, 4, 4, baseRgba);
            gpu.texture(batch, 1, 4, 4, aormRgba);
            gpu.texture(batch, 2, 0, 0, null);
            gpu.texture(batch, 3, 0, 0, null);
            gpu.texture(batch, 4, openPbrRgba ? 4 : 0, openPbrRgba ? 4 : 0, openPbrRgba);
            gpu.begin(frame);
            gpu.draw(batch, frame, true);
            gpu.draw(batch, frame, false);
            gpu.end(frame, null);
            await gpu.submitted();
            read2d.clearRect(0, 0, size, size);
            read2d.drawImage(canvas, 0, 0);
            const data = read2d.getImageData(0, 0, size, size).data;
            let maxLum = 0, sumLum = 0, rimLum = 0, rimN = 0, shadowRed = 0, shadowN = 0, litN = 0;
            const cx = size / 2, cy = size / 2;
            for (let y = 0; y < size; y++) {
                for (let x = 0; x < size; x++) {
                    const i = (y * size + x) * 4;
                    const r = data[i], g = data[i + 1], b = data[i + 2];
                    if (r === 0 && g === 0 && b === 0) continue;
                    const lum = (r + g + b) / 3;
                    litN++;
                    sumLum += lum;
                    if (lum > maxLum) maxLum = lum;
                    const dist = Math.hypot(x - cx, y - cy);
                    if (dist >= 52 && dist <= 63) { rimLum += lum; rimN++; }
                    if (x < cx - 18 && y > cy + 10) { shadowRed += r; shadowN++; }
                }
            }
            return {
                litN,
                maxLum,
                meanLum: sumLum / Math.max(1, litN),
                rimLum: rimLum / Math.max(1, rimN),
                shadowRed: shadowRed / Math.max(1, shadowN),
                rawHash: Array.from(data.subarray(0, 4096)).reduce((h, v) => ((h * 31) + v) >>> 0, 0),
            };
        }

        const darkMatte = solid(36, 44, 62, 255);
        const matteAorm = solid(255, 245, 0, 255);
        const ordinary = await renderCase(darkMatte, matteAorm, null);
        const coated = await renderCase(darkMatte, matteAorm, solid(255, 16, 0, 0));
        const fuzzed = await renderCase(darkMatte, matteAorm, solid(0, 26, 255, 0));
        const restored = await renderCase(darkMatte, matteAorm, null);

        const warmBase = solid(160, 74, 54, 255);
        const warmPlain = await renderCase(warmBase, matteAorm, null);
        const warmSss = await renderCase(warmBase, matteAorm, solid(0, 26, 0, 255));

        gpu.release(batch);
        gpu.dispose();
        return { ordinary, coated, fuzzed, restored, warmPlain, warmSss };
    })()"""
    reply = page.call("Runtime.evaluate", expression=script, awaitPromise=True, returnByValue=True)
    if "exceptionDetails" in reply:
        raise RuntimeError(reply["exceptionDetails"])
    res = reply["result"]["value"]
    ordinary, coated, fuzzed, restored = res["ordinary"], res["coated"], res["fuzzed"], res["restored"]
    warm_plain, warm_sss = res["warmPlain"], res["warmSss"]
    assert ordinary["litN"] > 5000, f"Sphere did not render: {ordinary}"
    assert coated["maxLum"] > ordinary["maxLum"] + 40, f"Coat highlight missing: ordinary={ordinary} coated={coated}"
    assert fuzzed["rimLum"] > ordinary["rimLum"] + 15, f"Fuzz grazing sheen missing: ordinary={ordinary} fuzzed={fuzzed}"
    assert restored == ordinary, f"Clearing OpenPBR slot did not restore exact ordinary fallback: {ordinary} vs {restored}"
    assert warm_sss["shadowRed"] > warm_plain["shadowRed"] + 5, f"Subsurface wrap glow missing: plain={warm_plain} sss={warm_sss}"
    print(
        f"WebGPU OpenPBR verified: ordinary maxLum={ordinary['maxLum']:.1f}, coat maxLum={coated['maxLum']:.1f}, "
        f"fuzz rim={fuzzed['rimLum']:.1f} (vs {ordinary['rimLum']:.1f}), "
        f"sss shadowR={warm_sss['shadowRed']:.1f} (vs {warm_plain['shadowRed']:.1f}), fallback exact match",
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--browser", required=True, type=Path)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--three-mf", action="store_true", help="Download and validate painted Bambu 3MF")
    modes.add_argument("--nodes", action="store_true", help="Check live Geometry Nodes presets and parameters")
    modes.add_argument("--modifiers", action="store_true", help="Check live Subdivision on a cube")
    modes.add_argument("--sculpt-mask", action="store_true", help="Check Sculpt Mask on the startup sphere")
    modes.add_argument("--openpbr", action="store_true", help="Check WebGPU OpenPBR coat, fuzz, subsurface and fallback")
    modes.add_argument("--touch", action="store_true", help="Check finger taps and drags, and pen strokes and their pressure")
    parser.add_argument("url")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as temp:
        work = Path(temp)
        profile = work / "profile"
        command = [
            str(args.browser), "--headless=new", "--disable-sync", "--no-first-run", "--disable-background-networking",
            "--enable-unsafe-webgpu", "--use-angle=swiftshader", "--enable-unsafe-swiftshader",
            "--remote-debugging-port=0", "--user-data-dir=" + str(profile), "about:blank",
        ]
        with browser_tree(command):
            portfile = profile / "DevToolsActivePort"
            until(portfile.exists, "Chromium did not start")
            port = portfile.read_text().splitlines()[0]
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/json/list", timeout=10) as response:
                tab = next(tab for tab in json.load(response) if tab["type"] == "page" and tab["url"] == "about:blank")
            socket = websocket.create_connection(tab["webSocketDebuggerUrl"], suppress_origin=True, timeout=30)
            try:
                check(Page(socket), args.url, work, mask_only=args.sculpt_mask, modifiers_only=args.modifiers,
                      nodes_only=args.nodes, three_mf=args.three_mf, openpbr_only=args.openpbr, touch_only=args.touch)
            finally:
                socket.close()
    if args.openpbr:
        print("WebGPU OpenPBR coat, fuzz, subsurface and ordinary fallback passed")
    elif args.three_mf:
        print("Painted 3MF download, filament palette and triangle colors passed")
    elif args.nodes:
        print("Geometry Nodes, Noise Asteroid, live parameter changes and Helix Pipe passed")
    elif args.modifiers:
        print("Cube Subdivision, hide, show and remove passed")
    elif args.touch:
        print("Finger tap and drag, and pen hover, press, stroke and pressure passed")
    elif args.sculpt_mask:
        print("Sculpt Mask, bypass, halo, grow, shrink and erase passed")
    else:
        print("New Scene, Delete, Undo, Redo, file selection, 1024 paint, save/reopen and painted UV preview passed")


if __name__ == "__main__":
    main()
