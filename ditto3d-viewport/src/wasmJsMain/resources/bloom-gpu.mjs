import {
    shader,
    shapes
} from "./viewport-layout.mjs";
export async function gpuBloom(device, format, sampler, white, matrix) {
    const pipelines = {},
        parameters = new Map();

    function params(key, value) {
        if (!parameters.has(key)) parameters.set(key, device.createBuffer({
            size: 16,
            usage: GPUBufferUsage.UNIFORM | GPUBufferUsage.COPY_DST
        }));
        const b = parameters.get(key);
        device.queue.writeBuffer(b, 0, value);
        return b;
    }
    for (const name of ["emissive", "blur", "comp"]) {
        const mesh = name === "emissive";
        const vertex = device.createShaderModule({
            code: await shader((mesh ? "emissive" : "backdrop") + ".vert.wgsl")
        });
        const fragment = device.createShaderModule({
            code: await shader(name + ".frag.wgsl")
        });
        const target = {
            format: name === "comp" ? format : "rgba16float"
        };
        if (name === "comp") target.blend = {
            color: {
                srcFactor: "one",
                dstFactor: "one"
            },
            alpha: {
                srcFactor: "one",
                dstFactor: "one"
            }
        };
        const desc = {
            layout: "auto",
            vertex: {
                module: vertex,
                buffers: mesh ? [{
                    arrayStride: 48,
                    attributes: [0, 3].map(i => ({
                        shaderLocation: i,
                        format: shapes.mesh.attrs[i][0],
                        offset: shapes.mesh.attrs[i][1]
                    }))
                }] : []
            },
            fragment: {
                module: fragment,
                targets: [target]
            }
        };
        if (mesh) desc.depthStencil = {
            format: "depth24plus",
            depthWriteEnabled: true,
            depthCompare: "less-equal"
        };
        pipelines[name] = await device.createRenderPipelineAsync(desc);
    }
    const textures = [];
    let depth;

    function resize(w, h) {
        textures.forEach(t => t.destroy());
        textures.length = 0;
        depth?.destroy();
        for (let i = 0; i < 2; i++) textures.push(device.createTexture({
            size: [w, h],
            format: "rgba16float",
            usage: GPUTextureUsage.RENDER_ATTACHMENT | GPUTextureUsage.TEXTURE_BINDING
        }));
        depth = device.createTexture({
            size: [w, h],
            format: "depth24plus",
            usage: GPUTextureUsage.RENDER_ATTACHMENT
        });
    }
    const bind = (key, texture, uniform) => device.createBindGroup({
        layout: pipelines[key].getBindGroupLayout(0),
        entries: [
            ...(key === "emissive" ? [{
                binding: 0,
                resource: {
                    buffer: matrix
                }
            }] : []), {
                binding: 1,
                resource: {
                    buffer: uniform
                }
            }, {
                binding: 2,
                resource: texture.createView()
            }, {
                binding: 6,
                resource: sampler
            }
        ]
    });
    return {
        draw(encoder, output, meshes) {
            const w = Math.max(16, output.width >> 2),
                h = Math.max(16, output.height >> 2);
            if (depth?.width !== w || depth?.height !== h) resize(w, h);
            const attachment = texture => ({
                view: texture.createView(),
                loadOp: "clear",
                storeOp: "store",
                clearValue: [0, 0, 0, 0]
            });
            let pass = encoder.beginRenderPass({
                colorAttachments: [attachment(textures[0])],
                depthStencilAttachment: {
                    view: depth.createView(),
                    depthLoadOp: "clear",
                    depthClearValue: 1,
                    depthStoreOp: "discard"
                }
            });
            pass.setPipeline(pipelines.emissive);
            for (const {
                    surface: m
                }
                of meshes) {
                const texture = m.maps?.[2] || white,
                    enabled = texture !== white;
                const values = new Float32Array([0, 0, 1, 1]);
                new Int32Array(values.buffer)[0] = Number(enabled);
                pass.setBindGroup(0, bind("emissive", texture, params("em" + enabled, values)));
                pass.setVertexBuffer(0, m.vertices);
                pass.setIndexBuffer(m.indices, "uint32");
                pass.drawIndexed(m.count);
            }
            pass.end();
            for (const spread of [1, 1.85])
                for (let axis = 0; axis < 2; axis++) {
                    pass = encoder.beginRenderPass({
                        colorAttachments: [attachment(textures[1 - axis])]
                    });
                    pass.setPipeline(pipelines.blur);
                    pass.setBindGroup(0, bind("blur", textures[axis], params("blur" + axis + spread,
                        new Float32Array([axis ? 0 : spread / w, axis ? spread / h : 0]))));
                    pass.draw(3);
                    pass.end();
                }
            pass = encoder.beginRenderPass({
                colorAttachments: [{
                    view: output.createView(),
                    loadOp: "load",
                    storeOp: "store"
                }]
            });
            pass.setPipeline(pipelines.comp);
            pass.setBindGroup(0, bind("comp", textures[0], params("strength", new Float32Array([.88]))));
            pass.draw(3);
            pass.end();
        },
        dispose() {
            for (const b of parameters.values()) b.destroy();
            textures.forEach(t => t.destroy());
            depth?.destroy();
        }
    };
}
