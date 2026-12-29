export async function decodeImage(bytes) {
    let bitmap;
    try {
        bitmap = await createImageBitmap(new Blob([bytes]));
        const {
            width,
            height
        } = bitmap;
        const context = new OffscreenCanvas(width, height).getContext("2d", {
            willReadFrequently: true
        });
        context.drawImage(bitmap, 0, 0);
        const {
            data
        } = context.getImageData(0, 0, width, height);
        const pixels = new Int32Array(width * height);
        const src = new Uint32Array(data.buffer, data.byteOffset, pixels.length);
        for (let i = 0; i < pixels.length; i++) {
            const c = src[i];
            pixels[i] = (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >>> 16) & 0xFF);
        }
        return {
            width,
            height,
            pixels
        };
    } catch {
        return null;
    } finally {
        bitmap?.close();
    }
}
export async function encodeImage(width, height, pixels, type, quality) {
    try {
        const canvas = new OffscreenCanvas(width, height),
            ctx = canvas.getContext("2d");
        const image = ctx.createImageData(width, height);
        const dst = new Uint32Array(image.data.buffer, image.data.byteOffset, pixels.length);
        for (let i = 0; i < pixels.length; i++) {
            const c = pixels[i];
            dst[i] = (c & 0xFF00FF00) | ((c & 0xFF) << 16) | ((c >>> 16) & 0xFF);
        }
        ctx.putImageData(image, 0, 0);
        const blob = await canvas.convertToBlob({
            type,
            quality
        });
        return blob.type === type ? new Uint8Array(await blob.arrayBuffer()) : null;
    } catch {
        return null;
    }
}
export default {
    decodeImage,
    encodeImage
};
