// Quarter-resolution emissive extraction, separable blur, additive composite.
export function glBloom(gl, canvas, programs) {
    let width = 0,
        height = 0,
        depth;
    const textures = [],
        targets = [];

    function release() {
        for (const tex of textures) gl.deleteTexture(tex);
        for (const fbo of targets) gl.deleteFramebuffer(fbo);
        gl.deleteRenderbuffer(depth);
        textures.length = targets.length = 0;
    }

    function resize(w, h) {
        release();
        width = w;
        height = h;
        const hdr = !!gl.getExtension("EXT_color_buffer_float");
        for (let i = 0; i < 2; i++) {
            const tex = gl.createTexture(),
                fbo = gl.createFramebuffer();
            textures.push(tex);
            targets.push(fbo);
            gl.bindTexture(gl.TEXTURE_2D, tex);
            gl.texStorage2D(gl.TEXTURE_2D, 1, hdr ? gl.RGBA16F : gl.RGBA8, w, h);
            for (const p of [gl.TEXTURE_MIN_FILTER, gl.TEXTURE_MAG_FILTER]) gl.texParameteri(gl.TEXTURE_2D, p, gl
                .LINEAR);
            for (const p of [gl.TEXTURE_WRAP_S, gl.TEXTURE_WRAP_T]) gl.texParameteri(gl.TEXTURE_2D, p, gl
            .CLAMP_TO_EDGE);
            gl.bindFramebuffer(gl.FRAMEBUFFER, fbo);
            gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tex, 0);
            if (i === 0) {
                depth = gl.createRenderbuffer();
                gl.bindRenderbuffer(gl.RENDERBUFFER, depth);
                gl.renderbufferStorage(gl.RENDERBUFFER, gl.DEPTH_COMPONENT24, w, h);
                gl.framebufferRenderbuffer(gl.FRAMEBUFFER, gl.DEPTH_ATTACHMENT, gl.RENDERBUFFER, depth);
            }
            if (gl.checkFramebufferStatus(gl.FRAMEBUFFER) !== gl.FRAMEBUFFER_COMPLETE) throw Error(
                "Incomplete bloom target");
        }
    }
    return {
        draw(frame, meshes) {
            const w = Math.max(16, canvas.width >> 2),
                h = Math.max(16, canvas.height >> 2);
            if (width !== w || height !== h) resize(w, h);
            gl.viewport(0, 0, w, h);
            gl.activeTexture(gl.TEXTURE0);
            gl.bindFramebuffer(gl.FRAMEBUFFER, targets[0]);
            gl.depthMask(true);
            gl.enable(gl.DEPTH_TEST);
            gl.disable(gl.BLEND);
            gl.clearColor(0, 0, 0, 0);
            gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
            const em = programs.emissive;
            gl.useProgram(em.program);
            gl.uniformMatrix4fv(em.uniforms.uViewProj, false, frame.matrix);
            gl.uniform2f(em.uniforms.uUdimGrid, 1, 1);
            for (const {
                    surface: m
                }
                of meshes) {
                gl.uniform1i(em.uniforms.uHasEmissive, m.maps?.[2] ? 1 : 0);
                gl.bindTexture(gl.TEXTURE_2D, m.maps?.[2] || null);
                gl.bindVertexArray(m.vao);
                gl.drawElements(gl.TRIANGLES, m.count, gl.UNSIGNED_INT, 0);
            }
            gl.disable(gl.DEPTH_TEST);
            gl.depthMask(false);
            gl.bindVertexArray(null);
            const blur = programs.blur;
            gl.useProgram(blur.program);
            for (const spread of [1, 1.85])
                for (let axis = 0; axis < 2; axis++) {
                    gl.bindFramebuffer(gl.FRAMEBUFFER, targets[1 - axis]);
                    gl.bindTexture(gl.TEXTURE_2D, textures[axis]);
                    gl.uniform2f(blur.uniforms.uStep, axis ? 0 : spread / w, axis ? spread / h : 0);
                    gl.drawArrays(gl.TRIANGLES, 0, 3);
                }
            gl.bindFramebuffer(gl.FRAMEBUFFER, null);
            gl.viewport(0, 0, canvas.width, canvas.height);
            gl.useProgram(programs.comp.program);
            gl.uniform1f(programs.comp.uniforms.uIntensity, .88);
            gl.enable(gl.BLEND);
            gl.blendFunc(gl.ONE, gl.ONE);
            gl.bindTexture(gl.TEXTURE_2D, textures[0]);
            gl.drawArrays(gl.TRIANGLES, 0, 3);
        },
        dispose: release
    };
}
