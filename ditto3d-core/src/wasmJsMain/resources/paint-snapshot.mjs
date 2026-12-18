// The kernel merges 64px tiles and flips Y for WebGPU. Keep immutable tile
// references for CPU sampling without retaining a chain of earlier snapshots.
const tile = 64;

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
                const row = y / tile;
                if (this.rows[row] === previous.rows[row]) this.rows[row] = previous.rows[row]?.slice() ?? [];
                for (let x = rect.x; x < rect.x + rect.width; x += tile) this.rows[row][x / tile] = page;
            }
            offset += rect.width * rect.height;
        }
    }

    argbAt(index) {
        const x = index % this.width;
        const y = Math.floor(index / this.width);
        const page = this.rows[Math.floor((this.height - 1 - y) / tile)]?.[Math.floor(x / tile)];
        const c = page ? page.data[page.offset + (y - page.rect.y) * page.rect.width + x - page.rect.x] : this.base[index];
        return (c & 0xff00ff00) | ((c & 255) << 16) | ((c >>> 16) & 255);
    }

    upload(version) {
        // The viewport can skip frames or be recreated while the UV editor is open.
        if (!this.rects || this.parent === version) {
            return {bytes: new Uint8Array(this.data.slice().buffer), rects: this.rects};
        }
        const pixels = this.base.slice();
        this.rows.forEach((row, ty) => row.forEach(({data, offset, rect}, tx) => {
            const x = tx * tile;
            const bottom = this.height - ty * tile;
            const length = Math.min(tile, this.width - x);
            for (let y = Math.max(0, bottom - tile); y < bottom; y++) {
                const start = offset + (y - rect.y) * rect.width + x - rect.x;
                pixels.set(data.subarray(start, start + length), y * this.width + x);
            }
        }));
        return {bytes: new Uint8Array(pixels.buffer)};
    }
}

export function applyPaintUpdate(previous, update) {
    const {width, height, rects, maps} = update;
    return maps.map((data, i) => data ? new PaintMap(previous?.[i], width, height, rects, data) : previous[i]);
}
