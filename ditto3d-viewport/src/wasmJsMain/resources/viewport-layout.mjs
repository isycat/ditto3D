export const shapes = {
    mesh: {
        stride: 48,
        attrs: [
            ["float32x3", 0],
            ["snorm16x2", 12],
            ["unorm8x4", 20],
            ["float32x2", 24]
        ]
    },
    point: {
        stride: 40,
        attrs: [
            ["float32x3", 0],
            ["float32x2", 12],
            ["float32x4", 20],
            ["float32", 36]
        ]
    },
    line: {
        stride: 28,
        attrs: [
            ["float32x3", 0],
            ["float32x4", 12]
        ]
    },
    sym_plane: {
        stride: 48,
        attrs: [
            ["float32x3", 0],
            ["float32x3", 12],
            ["float32x2", 24],
            ["float32x4", 32]
        ]
    }
};
export async function shader(name) {
    const response = await fetch(new URL("./shaders/" + name, import.meta.url));
    if (!response.ok) throw Error(response.statusText);
    return response.text();
}
export const plane = new Float32Array([
    [-1, -1],
    [1, -1],
    [-1, 1],
    [-1, 1],
    [1, -1],
    [1, 1]
].flatMap(
    ([u, v]) => [0, u, v, 1, 0, 0, u, v, 0.3, 0.65, 0.95, 0.25]));
