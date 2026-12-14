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
        for (let i = 0; i < pixels.length; i++) {
            const offset = i * 4;
            pixels[i] = (data[offset + 3] << 24) | (data[offset] << 16) | (data[offset + 1] << 8) | data[offset +
            2];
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
        for (let i = 0; i < pixels.length; i++) {
            const c = pixels[i],
                j = i * 4;
            image.data[j] = (c >>> 16) & 255;
            image.data[j + 1] = (c >>> 8) & 255;
            image.data[j + 2] = c & 255;
            image.data[j + 3] = c >>> 24;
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
