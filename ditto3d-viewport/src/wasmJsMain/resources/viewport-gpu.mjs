import {
    shapes,
    shader
} from "./viewport-layout.mjs";
import {
    gpuBloom
} from "./bloom-gpu.mjs";
export async function createGpu(canvas) {
    const adapter = await navigator.gpu?.requestAdapter();
    if (!adapter) return null;
    const device = await adapter.requestDevice();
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
            const vertexParams = buffer(80, GPUBufferUsage.UNIFORM),
                fragmentParams = buffer(80, GPUBufferUsage.UNIFORM);
            uniforms[name] = [vertexParams, fragmentParams];
            const descriptor = {
                layout: "auto",
                vertex: {
                    module: vertex,
                    entryPoint: "main",
                    buffers: [{
                        arrayStride: stride,
                        attributes: attrs.map(([format, offset], shaderLocation) => ({
                            shaderLocation,
                            format,
                            offset
                        }))
                    }]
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
                const entries = [{
                    binding: 0,
                    resource: {
                        buffer: vertexParams
                    }
                }];
                if (name === "mesh" || name === "sym_plane") entries.push({
                    binding: 1,
                    resource: {
                        buffer: fragmentParams
                    }
                });
                if (name === "mesh") {
                    for (let binding = 2; binding <= 5; binding++) entries.push({
                        binding,
                        resource: white.createView()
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
                    binding: 2 + i,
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
        geometry(name, data, indices) {
            return {
                name,
                vertices: upload(data, GPUBufferUsage.VERTEX),
                indices: indices && upload(indices, GPUBufferUsage.INDEX),
                count: indices ? indices.byteLength / 4 : data.byteLength / shapes[name].stride
            };
        },
        texture(batch, slot, width, height, rgba) {
            if (!batch.maps) {
                batch.maps = Array(4).fill(white);
                batch.params = buffer(80, GPUBufferUsage.UNIFORM);
            }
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
        begin(frame) {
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
            fragment[7] = frame.opacity;
            const modes = new Int32Array(fragment.buffer);
            modes[8] = 1;
            modes[9] = frame.xray ? 3 : 0;
            for (const [v, f] of Object.values(uniforms)) {
                device.queue.writeBuffer(v, 0, vertex);
                device.queue.writeBuffer(f, 0, fragment);
            }
            encoder = device.createCommandEncoder();
            pass = encoder.beginRenderPass({
                colorAttachments: [{
                    view: context.getCurrentTexture().createView(),
                    clearValue: [.15, .16, .18, 1],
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
            if (batch.maps && !depth) {
                const params = new Float32Array(20),
                    modes = new Int32Array(params.buffer);
                params.set(frame.direction);
                params[7] = frame.opacity;
                modes[8] = 1;
                modes[9] = frame.xray ? 3 : 0;
                batch.maps.forEach((tex, i) => modes[11 + i] = Number(tex !== white));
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
            depthTexture?.destroy();
            context.unconfigure();
            device.destroy();
        }
    };
}
