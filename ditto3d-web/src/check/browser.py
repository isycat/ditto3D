"""Exercise a served ditto3D site using Chromium and websocket-client. No browser profile is reused."""

import argparse
import base64
import hashlib
import json
import subprocess
import tempfile
import time
import urllib.request
from pathlib import Path

import websocket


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

    def has_viewport(self):
        return self.evaluate("!!document.querySelector('canvas[style*=fixed]')")


def check(page, url, work):
    for domain in ("Page", "DOM", "Runtime", "Network"):
        page.call(domain + ".enable")
    page.call("Page.setInterceptFileChooserDialog", enabled=True)
    # A fixed CSS viewport keeps these clicks on the actual Compose controls across desktop scale factors.
    page.call("Emulation.setDeviceMetricsOverride", width=1330, height=678, deviceScaleFactor=1, mobile=False)
    page.call("Page.navigate", url=url)
    until(lambda: page.evaluate("[...document.querySelectorAll('*')].some(e=>e.shadowRoot?.querySelector('canvas'))"),
          "Compose did not start")
    time.sleep(1)
    assert not page.has_viewport(), "A document opened on startup"
    page.click(530, 338)
    page.file_chooser()
    assert ".ditto3d" in page.evaluate("document.querySelector('input[type=file]').accept")
    page.evaluate("document.querySelector('input[type=file]').dispatchEvent(new Event('cancel'))")
    assert not page.has_viewport(), "Cancellation opened a document"
    page.click(530, 202)
    until(page.has_viewport, "Home > New scene did not open the WebGPU viewport")
    until(lambda: page.meshes() == 1, "The startup mesh was not presented")
    time.sleep(0.5)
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


def check_paint(page, work):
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
    painted = page.center_pixels()
    page.shortcut("z")
    until(lambda: page.center_pixels() != painted, "Undo did not remove the stroke")
    page.shortcut("y")
    until(lambda: page.center_pixels() == painted, "Redo did not redraw the stroke")
    # Edit hides the brush outline, which otherwise remains at the end of the last stroke.
    page.click(560, 66)
    time.sleep(0.5)
    surface = page.center_pixels()
    saved = save_scene(page, work, "painted")
    data = saved.read_bytes()
    assert b"DMPAINT1" in data and data.endswith(b"D3DPAINT"), "Missing paint stack"
    reopen_scene(page, saved)
    page.click(560, 66)
    until(lambda: page.center_pixels() == surface, "Paint moved or disappeared on reopen")
    assert save_scene(page, work, "restored").read_bytes() == data, "Paint changed across saves"
    paint_mode()
    restored = page.center_pixels()
    stroke(30)
    until(lambda: page.center_pixels() != restored, "Restored paint could not be edited")
    page.click(560, 66)
    until(lambda: page.center_pixels() != surface, "New stroke did not change surface")
    assert save_scene(page, work, "edited").read_bytes() != data, "New stroke was not saved"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--browser", required=True, type=Path)
    parser.add_argument("url")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as temp:
        work = Path(temp)
        profile = work / "profile"
        process = subprocess.Popen(
            [str(args.browser), "--headless=new", "--disable-sync", "--no-first-run", "--disable-background-networking",
             "--enable-unsafe-webgpu", "--use-angle=swiftshader", "--enable-unsafe-swiftshader",
             "--remote-debugging-port=0", "--user-data-dir=" + str(profile), "about:blank"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        )
        try:
            portfile = profile / "DevToolsActivePort"
            until(portfile.exists, "Chromium did not start")
            port = portfile.read_text().splitlines()[0]
            with urllib.request.urlopen(f"http://127.0.0.1:{port}/json/list", timeout=10) as response:
                tab = next(tab for tab in json.load(response) if tab["type"] == "page" and tab["url"] == "about:blank")
            socket = websocket.create_connection(tab["webSocketDebuggerUrl"], suppress_origin=True, timeout=30)
            try:
                check(Page(socket), args.url, work)
            finally:
                socket.close()
        finally:
            process.terminate()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=5)
    print("New Scene, Delete, Undo, Redo, rendered pixels, native file selection, scene and paint save/reopen passed")


if __name__ == "__main__":
    main()
