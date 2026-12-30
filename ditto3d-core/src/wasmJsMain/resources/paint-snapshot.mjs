// The kernel merges 64px tiles and flips Y for WebGPU. Keep immutable tile
// references for CPU sampling without retaining a chain of earlier snapshots.
const tile = 64;
let cachedPreviewSrcW = 0;
let cachedPreviewDstW = 0;
let cachedPreviewSrcX = null;

function previewSrcX(srcW, dstW) {
    if (cachedPreviewSrcX && cachedPreviewSrcW === srcW && cachedPreviewDstW === dstW) {
        return cachedPreviewSrcX;
    }
    const srcX = new Int32Array(dstW);
    const denX = 2 * dstW;
    for (let x = 0; x < dstW; x++) srcX[x] = (((x * 2 + 1) * srcW) / denX) | 0;
    cachedPreviewSrcW = srcW;
    cachedPreviewDstW = dstW;
    cachedPreviewSrcX = srcX;
    return srcX;
}

class PaintMap {
    constructor(previous, width, height, rects, data) {
        this.version = {};
        this.parent = previous?.version;
        this.width = width;
        this.height = height;
        this.data = data;
        if (data.length === width * height && rects.length === 1) {
            this.base = data;
            this.rows = [];
            return;
        }
        if (!previous || previous.width !== width || previous.height !== height) {
            throw Error("Paint update has no matching baseline");
        }
        this.rects = rects;
        this.base = previous.base;
        this.rows = previous.rows.slice();
        let offset = 0;
        for (const rect of rects) {
            const page = {data, offset, rect};
            const bottom = height - rect.y;
            for (let y = bottom - rect.height; y < bottom; y += tile) {
                const row = y >> 6;
                if (this.rows[row] === previous.rows[row]) this.rows[row] = previous.rows[row]?.slice() ?? [];
                const targetRow = this.rows[row];
                for (let x = rect.x; x < rect.x + rect.width; x += tile) targetRow[x >> 6] = page;
            }
            offset += rect.width * rect.height;
        }
    }

    argbAt(index) {
        const w = this.width;
        const y = (index / w) | 0;
        const x = index - y * w;
        const row = this.rows[(this.height - 1 - y) >> 6];
        const page = row ? row[x >> 6] : undefined;
        const c = page ? page.data[page.offset + (y - page.rect.y) * page.rect.width + x - page.rect.x] : this.base[index];
        return (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
    }

    copyArgbRange(dst, start, count) {
        const w = this.width;
        const h = this.height;
        const rows = this.rows;
        const base = this.base;
        let idx = start;
        let remaining = count;
        let out = 0;
        let y = (idx / w) | 0;
        let x = idx - y * w;
        while (remaining > 0) {
            const take = Math.min(remaining, w - x);
            const row = rows[(h - 1 - y) >> 6];
            if (!row) {
                for (let i = 0; i < take; i++) {
                    const c = base[idx + i];
                    dst[out + i] = (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
                }
            } else {
                let i = 0;
                while (i < take) {
                    const tx = (x + i) >> 6;
                    const runEnd = Math.min(take, ((tx + 1) << 6) - x);
                    const page = row[tx];
                    if (page) {
                        const pData = page.data;
                        const pOff = page.offset + (y - page.rect.y) * page.rect.width - page.rect.x + x;
                        for (; i < runEnd; i++) {
                            const c = pData[pOff + i];
                            dst[out + i] = (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
                        }
                    } else {
                        for (; i < runEnd; i++) {
                            const c = base[idx + i];
                            dst[out + i] = (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
                        }
                    }
                }
            }
            idx += take;
            out += take;
            remaining -= take;
            x = 0;
            y++;
        }
    }

    copyPreviewRows(dst, dstW, dstH, rowStart, rowCount) {
        const srcW = this.width;
        const srcH = this.height;
        const rows = this.rows;
        const base = this.base;
        const srcX = previewSrcX(srcW, dstW);
        const denY = 2 * dstH;
        let out = 0;
        for (let dy = 0; dy < rowCount; dy++) {
            const sy = ((((rowStart + dy) * 2 + 1) * srcH) / denY) | 0;
            const rowOff = sy * srcW;
            const row = rows[(srcH - 1 - sy) >> 6];
            if (!row) {
                for (let x = 0; x < dstW; x++) {
                    const c = base[rowOff + srcX[x]];
                    dst[out++] = (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
                }
            } else {
                let lastTx = -1;
                let page = undefined;
                let pData = null;
                let pOff = 0;
                for (let x = 0; x < dstW; x++) {
                    const sx = srcX[x];
                    const tx = sx >> 6;
                    if (tx !== lastTx) {
                        lastTx = tx;
                        page = row[tx];
                        if (page) {
                            pData = page.data;
                            pOff = page.offset + (sy - page.rect.y) * page.rect.width - page.rect.x;
                        }
                    }
                    const c = page ? pData[pOff + sx] : base[rowOff + sx];
                    dst[out++] = (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
                }
            }
        }
    }

    upload(version) {
        // The viewport can skip frames or be recreated while the UV editor is open.
        if (!this.rects || this.parent === version) {
            return {bytes: new Uint8Array(this.data.slice().buffer), rects: this.rects};
        }
        const pixels = this.base.slice();
        const rows = this.rows;
        const w = this.width;
        const h = this.height;
        for (let ty = 0; ty < rows.length; ty++) {
            const row = rows[ty];
            if (!row) continue;
            const bottom = h - (ty << 6);
            const y0 = bottom > tile ? bottom - tile : 0;
            for (let tx = 0; tx < row.length; tx++) {
                const page = row[tx];
                if (!page) continue;
                const {data, offset, rect} = page;
                const x = tx << 6;
                const length = Math.min(tile, w - x);
                const xOff = x - rect.x;
                for (let y = y0; y < bottom; y++) {
                    const start = offset + (y - rect.y) * rect.width + xOff;
                    pixels.set(data.subarray(start, start + length), y * w + x);
                }
            }
        }
        return {bytes: new Uint8Array(pixels.buffer)};
    }
}

export function applyPaintUpdate(previous, update) {
    const {width, height, rects, maps} = update;
    return maps.map((data, i) => data ? new PaintMap(previous?.[i], width, height, rects, data) : previous[i]);
}
