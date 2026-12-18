(async () => {
    const {WorkerScene} = await import("./scene-actor.mjs");
    const {createGpu} = await import("./viewport-gpu.mjs");
    const scene = new WorkerScene();
    const gpu = await createGpu(document.createElement("canvas"));
    const originalTexture = GPUQueue.prototype.writeTexture;
    const originalBuffer = GPUQueue.prototype.writeBuffer;
    let textureBytes = 0, vertexBytes = 0;
    try {
        const mesh = BigInt(await scene.primitive("cube", [2]));
        const paint = (command, ...args) => scene.paintCommand(String(mesh), command, args);
        await paint("create", 512, 1, 0);
        await paint("fill", .4,.45,.5,1,.2,.4,0);
        const layer = await paint("paint");
        const before = await paint("snapshotRgba");
        const cube = await scene.snapshot(mesh);
        const batch = gpu.geometry("mesh", cube.vertices, cube.indices);
        gpu.texture(batch, 0, 512, 512, before.maps[0].upload().bytes);
        const id = BigInt(await scene.primitive("grid", [2,2,192,192]));
        await scene.meshOperation("setMode", id, [2]);
        const first = await scene.command("surfaceSnapshot", {id});
        const grid = gpu.geometry("mesh", first.vertices, first.indices);
        GPUQueue.prototype.writeTexture = function(dst, data, ...rest) {
            if (dst.texture === batch.maps[0]) textureBytes += data.byteLength;
            return originalTexture.call(this, dst, data, ...rest);
        };
        GPUQueue.prototype.writeBuffer = function(buffer, offset, data, ...rest) {
            if (buffer === grid.vertices) vertexBytes += data.byteLength;
            return originalBuffer.call(this, buffer, offset, data, ...rest);
        };
        await scene.paintCommand(String(mesh), "dabs2d",
            [layer,0,0,0,0,1,0,1,0,0,.4,.5,.015,1,0,0,0,1], [Float32Array.of(.2,.2,.8,.8)]);
        const after = await paint("snapshotRgba");
        const {bytes, rects} = after.maps[0].upload(before.maps[0].version);
        gpu.texture(batch, 0, 512, 512, bytes, rects);
        await scene.command("input", {id, op:"sculpt",
            args:[0,0,0, 0,1,0, 0,0,.08,.4,0,0,0,1,1,1, 0,0,0,.5,.1,0]});
        const changed = await scene.command("surfaceSnapshot", {id, version:first.version});
        gpu.updateVertices(grid, changed.patches);
        await gpu.submitted();
        if (textureBytes !== 2*64*64*4 || !vertexBytes || vertexBytes >= first.vertices.byteLength/4)
            throw Error("Unexpected WebGPU bytes " + JSON.stringify({textureBytes, vertexBytes}));
        return {textureBytes, vertexBytes};
    } finally {
        GPUQueue.prototype.writeTexture = originalTexture;
        GPUQueue.prototype.writeBuffer = originalBuffer;
        scene.close();
        gpu.dispose();
    }
})()
