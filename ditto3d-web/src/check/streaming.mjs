(async () => {
    const {WorkerScene} = await import("./scene-actor.mjs");
    const viewport = await import("./ditto3d-viewport-worker.mjs");
    const scene = new WorkerScene();
    await viewport.openViewport(document.createElement("canvas"));
    const originalTexture = GPUQueue.prototype.writeTexture;
    const originalBuffer = GPUQueue.prototype.writeBuffer;
    let textureBytes = 0, vertexBytes = 0;
    const show = (id, {vertices, indices}) => viewport.setMesh(id, new Uint8Array(vertices), new Uint8Array(indices), new Int32Array(0), 0);
    try {
        const mesh = BigInt(await scene.primitive("cube", [2]));
        const paint = (command, ...args) => scene.paintCommand(String(mesh), command, args);
        await paint("create", 512, 1, 0);
        await paint("fill", .4,.45,.5,1,.2,.4,0);
        const layer = await paint("paint");
        const before = await paint("snapshotRgba");
        show(mesh, await scene.snapshot(mesh));
        viewport.setTexture(mesh, 0, 0, 512, 512, before.maps[0].upload().bytes);
        const id = BigInt(await scene.primitive("grid", [2,2,192,192]));
        await scene.meshOperation("setMode", id, [2]);
        const first = await scene.command("surfaceSnapshot", {id});
        const fullVertexBytes = first.vertices.byteLength;
        show(id, first);
        // One array holds the texels of every area, so count what each write takes from it.
        GPUQueue.prototype.writeTexture = function(dst, data, layout, size) {
            const [width, height] = Symbol.iterator in size ? size : [size.width, size.height];
            textureBytes += width * height * 4;
            return originalTexture.call(this, dst, data, layout, size);
        };
        // Offsets and lengths are in elements of the array: bytes here.
        GPUQueue.prototype.writeBuffer = function(buffer, offset, data, start = 0, size = data.byteLength - start) {
            vertexBytes += size;
            return originalBuffer.call(this, buffer, offset, data, start, size);
        };
        await scene.paintCommand(String(mesh), "dabs2d",
            [layer,0,0,0,0,0,1,0,1,0,0,.4,.5,.015,1,0,0,0,1], [Float32Array.of(.2,.2,.8,.8)]);
        const after = await paint("snapshotRgba");
        const {bytes, rects} = after.maps[0].upload(before.maps[0].version);
        viewport.updateTexture(mesh, 0, 0, Int32Array.from(rects.flatMap(r => [r.x, r.y, r.width, r.height])), bytes);
        await scene.command("input", {id, op:"sculpt",
            args:[0,0,0, 0,1,0, 0,0,.08,.4,0,0,0,1,1,1, 0,0,0,.5,.1,0]});
        const changed = await scene.command("surfaceSnapshot", {id, version:first.version});
        for (const patch of changed.patches) viewport.moveVertices(id, patch.offset, patch.bytes);
        await viewport.finishDrawing();
        if (textureBytes !== 2*64*64*4 || !vertexBytes || vertexBytes >= fullVertexBytes/4)
            throw Error("Unexpected WebGPU bytes " + JSON.stringify({textureBytes, vertexBytes}));
        return {textureBytes, vertexBytes};
    } finally {
        GPUQueue.prototype.writeTexture = originalTexture;
        GPUQueue.prototype.writeBuffer = originalBuffer;
        scene.close();
        viewport.closeViewport();
    }
})()
