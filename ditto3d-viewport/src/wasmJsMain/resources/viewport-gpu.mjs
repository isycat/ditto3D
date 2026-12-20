import {
    shapes,
    shader
} from "./viewport-layout.mjs";
import {
    gpuBloom
} from "./bloom-gpu.mjs";
export function writeVertices(queue, buffer, patches) {
    for (const {offset, bytes} of patches) queue.writeBuffer(buffer, offset, bytes);
}

export function writeRects(queue, texture, bytes, rects) {
    let offset = 0;
    for (const {x, y, width, height} of rects) {
        queue.writeTexture({texture, origin: [x, y]}, bytes.subarray(offset, offset + width * height * 4),
            {bytesPerRow: width * 4}, [width, height]);
        offset += width * height * 4;
    }
}

export async function createGpu(canvas) {
    const adapter = await navigator.gpu?.requestAdapter();
    if (!adapter) return null;
    const device = await adapter.requestDevice().catch(() => null);
    if (!device) return null;
    const format = navigator.gpu.getPreferredCanvasFormat();
    const pipelines = {},
        groups = {},
        uniforms = {},
        materialTextures = new Set();
    const resources = new Set();

    function buffer(size, usage) {
        const b = device.createBuffer({
            size: Math.max(4, size),
            usage: usage | GPUBufferUsage.COPY_DST
        });
        resources.add(b);
        return b;
    }
    const white = device.createTexture({
        size: [1, 1],
        format: "rgba8unorm",
        usage: GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST
    });
    device.queue.writeTexture({
        texture: white
    }, new Uint8Array([255, 255, 255, 255]), {
        bytesPerRow: 4
    }, [1, 1]);
    const transparentBlack = device.createTexture({
        size: [1, 1],
        format: "rgba8unorm",
        usage: GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST
    });
    device.queue.writeTexture({
        texture: transparentBlack
    }, new Uint8Array([0, 0, 0, 0]), {
        bytesPerRow: 4
    }, [1, 1]);
    const OPENPBR_SLOT = 4;
    const MAP_SLOTS = 5;
    const fallbackTexture = slot => slot === OPENPBR_SLOT ? transparentBlack : white;
    const textureBinding = slot => slot < 4 ? 2 + slot : 3 + slot;
    const sampler = device.createSampler({
        addressModeU: "repeat", addressModeV: "repeat",
        magFilter: "linear",
        minFilter: "linear"
    });
    try {
        for (const [name, {
                attrs,
                stride
            }] of Object.entries(shapes)) {
            const [vertex, fragment] = await Promise.all(["vert", "frag"].map(async stage => {
                const module = device.createShaderModule({
                    code: await shader(name + "." + stage + ".wgsl")
                });
                const info = await module.getCompilationInfo();
                const errors = info.messages.filter(m => m.type === "error");
                if (errors.length) throw Error(errors.map(m => m.lineNum + ": " + m.message).join(
                    "\n"));
                return module;
            }));
            const vertexParams = attrs && buffer(80, GPUBufferUsage.UNIFORM);
            const fragmentParams = buffer(name === "grid" ? 208 : 80, GPUBufferUsage.UNIFORM);
            uniforms[name] = [vertexParams, fragmentParams];
            const descriptor = {
                layout: "auto",
                vertex: {
                    module: vertex,
                    entryPoint: "main",
                    buffers: attrs ? [{
                        arrayStride: stride,
                        attributes: attrs.map(([format, offset], shaderLocation) => ({
                            shaderLocation,
                            format,
                            offset
                        }))
                    }] : []
                },
                fragment: {
                    module: fragment,
                    entryPoint: "main",
                    targets: [{
                        format,
                        blend: {
                            color: {
                                srcFactor: "src-alpha",
                                dstFactor: "one-minus-src-alpha"
                            },
                            alpha: {
                                srcFactor: "one",
                                dstFactor: "one-minus-src-alpha"
                            }
                        }
                    }]
                },
                primitive: {
                    topology: name === "line" ? "line-list" : "triangle-list"
                },
                depthStencil: {
                    format: "depth24plus",
                    depthWriteEnabled: false,
                    depthCompare: "less-equal"
                }
            };
            for (const depth of name === "mesh" ? [false, true] : [false]) {
                const key = name + (depth ? "Depth" : "");
                descriptor.fragment.targets[0].writeMask = depth ? 0 : GPUColorWrite.ALL;
                descriptor.depthStencil.depthWriteEnabled = depth;
                const pipe = await device.createRenderPipelineAsync(descriptor);
                pipelines[key] = pipe;
                if (name === "line") {
                    // The brush cursor and editor handles are foreground lines, as on the desktop.
                    const overlay = await device.createRenderPipelineAsync({
                        ...descriptor,
                        depthStencil: { ...descriptor.depthStencil, depthCompare: "always" }
                    });
                    pipelines.foreground = overlay;
                    groups.foreground = device.createBindGroup({
                        layout: overlay.getBindGroupLayout(0),
                        entries: [{ binding: 0, resource: { buffer: vertexParams } }]
                    });
                }
                const entries = vertexParams ? [{
                    binding: 0,
                    resource: {
                        buffer: vertexParams
                    }
                }] : [];
                if (name === "mesh" || name === "sym_plane" || name === "grid") entries.push({
                    binding: 1,
                    resource: {
                        buffer: fragmentParams
                    }
                });
                if (name === "mesh") {
                    for (let slot = 0; slot < MAP_SLOTS; slot++) entries.push({
                        binding: textureBinding(slot),
                        resource: fallbackTexture(slot).createView()
                    });
                    entries.push({
                        binding: 6,
                        resource: sampler
                    });
                }
                groups[key] = device.createBindGroup({
                    layout: pipe.getBindGroupLayout(0),
                    entries
                });
            }
        }
    } catch (e) {
        device.destroy();
        throw e;
    }
    const clampSampler = device.createSampler({ magFilter: "linear", minFilter: "linear" });
    const bloom = await gpuBloom(device, format, clampSampler, white, uniforms.mesh[0]);
    const context = canvas.getContext("webgpu");
    context.configure({
        device,
        format,
        alphaMode: "opaque"
    });
    let depthTexture, encoder, pass;
    let frameCounter = 0;

    function bindMaterial(batch) {
        batch.groups = {};
        for (const key of ["mesh", "meshDepth"]) {
            const entries = [{
                    binding: 0,
                    resource: {
                        buffer: uniforms.mesh[0]
                    }
                }, {
                    binding: 1,
                    resource: {
                        buffer: batch.params
                    }
                },
                ...batch.maps.map((texture, i) => ({
                    binding: textureBinding(i),
                    resource: texture.createView()
                })), {
                    binding: 6,
                    resource: sampler
                }
            ];
            batch.groups[key] = device.createBindGroup({
                layout: pipelines[key].getBindGroupLayout(0),
                entries
            });
        }
    }

    function upload(data, usage) {
        const b = buffer(data.byteLength, usage);
        if (data.byteLength) device.queue.writeBuffer(b, 0, data);
        return b;
    }
    return {
        name: "WebGPU",
        submitted: () => device.queue.onSubmittedWorkDone(),
        geometry(name, data, indices) {
            return {
                name,
                vertices: upload(data, GPUBufferUsage.VERTEX),
                indices: indices && upload(indices, GPUBufferUsage.INDEX),
                count: indices ? indices.byteLength / 4 : data.byteLength / shapes[name].stride
            };
        },
        foreground(batch, data) {
            if (data) {
                if (!batch || batch.vertices.size < data.byteLength) {
                    if (batch) this.release(batch);
                    batch = this.geometry("line", data);
                } else {
                    if (data.byteLength) device.queue.writeBuffer(batch.vertices, 0, data);
                    batch.count = data.byteLength / shapes.line.stride;
                }
            }
            if (batch?.count) {
                pass.setPipeline(pipelines.foreground);
                pass.setBindGroup(0, groups.foreground);
                pass.setVertexBuffer(0, batch.vertices);
                pass.draw(batch.count);
            }
            return batch;
        },
        updateVertices(batch, patches) {
            writeVertices(device.queue, batch.vertices, patches);
        },
        texture(batch, slot, width, height, rgba, rects) {
            if (slot < 0 || slot >= MAP_SLOTS) return;
            if (!batch.maps) {
                batch.maps = Array.from({length: MAP_SLOTS}, (_, i) => fallbackTexture(i));
                batch.params = buffer(80, GPUBufferUsage.UNIFORM);
            }
            if (!rgba) {
                if (materialTextures.delete(batch.maps[slot])) batch.maps[slot].destroy();
                batch.maps[slot] = fallbackTexture(slot);
                bindMaterial(batch);
                return;
            }
            const existing = batch.maps[slot];
            if (materialTextures.has(existing) && existing.width === width && existing.height === height) {
                if (rects) writeRects(device.queue, existing, rgba, rects);
                else device.queue.writeTexture({texture: existing}, rgba, {bytesPerRow: width * 4}, [width, height]);
                return;
            }
            if (rects) throw Error("Missing texture for partial update");
            const texture = device.createTexture({
                size: [width, height],
                format: "rgba8unorm",
                usage: GPUTextureUsage.COPY_DST | GPUTextureUsage.TEXTURE_BINDING
            });
            device.queue.writeTexture({
                texture
            }, rgba, {
                bytesPerRow: width * 4
            }, [width, height]);
            if (materialTextures.delete(batch.maps[slot])) batch.maps[slot].destroy();
            batch.maps[slot] = texture;
            materialTextures.add(texture);
            bindMaterial(batch);
        },
        replace(previous, current) {
            for (const b of [previous.vertices, previous.indices])
                if (resources.delete(b)) b.destroy();
            current.groups = previous.groups;
            current.maps = previous.maps;
            current.params = previous.params;
        },
        release(batch) {
            for (const b of [batch.vertices, batch.indices, batch.params])
                if (resources.delete(b)) b.destroy();
            for (const texture of batch.maps || [])
                if (materialTextures.delete(texture)) texture.destroy();
        },
        begin(frame) {
            frameCounter++;
            if (depthTexture?.width !== canvas.width || depthTexture?.height !== canvas.height) {
                depthTexture?.destroy();
                depthTexture = device.createTexture({
                    size: [canvas.width, canvas.height],
                    format: "depth24plus",
                    usage: GPUTextureUsage.RENDER_ATTACHMENT
                });
            }
            const vertex = new Float32Array(20);
            vertex.set(frame.matrix);
            vertex.set([canvas.width, canvas.height], 16);
            const fragment = new Float32Array(20);
            fragment.set(frame.direction);
            fragment.set(frame.eye, 4);
            fragment[7] = frame.opacity;
            const modes = new Int32Array(fragment.buffer);
            modes[8] = Number(frame.orthographic);
            modes[9] = frame.shading;
            modes[10] = frame.solo;
            fragment[18] = frame.displacementScale ?? 0;
            for (const [v, f] of Object.values(uniforms)) {
                if (!v) continue;
                device.queue.writeBuffer(v, 0, vertex);
                device.queue.writeBuffer(f, 0, fragment);
            }
            encoder = device.createCommandEncoder();
            pass = encoder.beginRenderPass({
                colorAttachments: [{
                    view: context.getCurrentTexture().createView(),
                    clearValue: frame.background,
                    loadOp: "clear",
                    storeOp: "store"
                }],
                depthStencilAttachment: {
                    view: depthTexture.createView(),
                    depthLoadOp: "clear",
                    depthClearValue: 1,
                    depthStoreOp: "discard"
                }
            });
        },
        draw(batch, frame, depth) {
            const key = batch.name + (depth ? "Depth" : "");
            if (batch.maps && batch._paramsFrame !== frameCounter) {
                batch._paramsFrame = frameCounter;
                const params = new Float32Array(20),
                    modes = new Int32Array(params.buffer);
                params.set(frame.direction);
                params.set(frame.eye, 4);
                params[7] = frame.opacity;
                modes[8] = Number(frame.orthographic);
                modes[9] = frame.shading;
                modes[10] = frame.solo;
                batch.maps.forEach((tex, i) => modes[11 + i] = Number(materialTextures.has(tex)));
                params[18] = frame.displacementScale ?? 0;
                device.queue.writeBuffer(batch.params, 0, params);
            }
            pass.setPipeline(pipelines[key]);
            pass.setBindGroup(0, batch.groups?.[key] || groups[key]);
            pass.setVertexBuffer(0, batch.vertices);
            if (batch.indices) {
                pass.setIndexBuffer(batch.indices, "uint32");
                pass.drawIndexed(batch.count);
            } else pass.draw(batch.count);
        },
        grid(parameters) {
            device.queue.writeBuffer(uniforms.grid[1], 0, parameters);
            pass.setPipeline(pipelines.grid);
            pass.setBindGroup(0, groups.grid);
            pass.draw(3);
        },
        end(frame, meshes) {
            pass.end();
            if (meshes) bloom.draw(encoder, context.getCurrentTexture(), meshes);
            device.queue.submit([encoder.finish()]);
        },
        dispose() {
            bloom.dispose();
            for (const texture of materialTextures) texture.destroy();
            for (const b of resources) b.destroy();
            white.destroy();
            transparentBlack.destroy();
            depthTexture?.destroy();
            context.unconfigure();
            device.destroy();
        }
    };
}
