//! Images: RGBA f32 pixels (grayscale keeps its value in all of R, G, B and alpha 1), sampling with
//! pixel centres at (x + 0.5) / w, and the quantization of each storage format.

#[derive(Clone)]
pub struct Image {
    pub w: usize,
    pub h: usize,
    pub color: bool,
    pub px: Vec<[f32; 4]>,
}

/// A node result whose pixels are all the same: kept as its one value instead of `w * h` copies
/// (an 8192² uniform colour is 1 GiB as an `Image`). `expand` gives back the identical image.
#[derive(Clone, Copy, Debug)]
pub struct Uniform {
    pub w: usize,
    pub h: usize,
    pub color: bool,
    pub px: [f32; 4],
}

impl Uniform {
    pub fn expand(&self) -> Image {
        Image::new(self.w, self.h, self.color, self.px)
    }
    /// Same size, colour and value bits (NaN payloads and signed zeros included).
    pub fn same(&self, o: &Uniform) -> bool {
        (self.w, self.h, self.color) == (o.w, o.h, o.color) && self.px.map(f32::to_bits) == o.px.map(f32::to_bits)
    }
}

/// Pixel values in a node's storage format: UNORM codes, half bits, or f32.
#[derive(Clone, Debug)]
pub enum PackedData {
    U8(Vec<u8>),
    U16(Vec<u16>),
    F16(Vec<u16>),
    F32(Vec<f32>),
}

/// A node result in its own storage format and channel count (gray: one value per pixel instead
/// of `(g, g, g, 1)`): up to 16 times smaller than an `Image`. Only made when every value comes
/// back with identical bits (`pack`), so `expand` gives back the identical image.
#[derive(Clone, Debug)]
pub struct Packed {
    pub w: usize,
    pub h: usize,
    pub color: bool,
    pub data: PackedData,
}

/// Half bits of an f32 that a half holds exactly (others are caught by `pack`'s check).
fn f16_bits(v: f32) -> u16 {
    let b = v.to_bits();
    let sign = ((b >> 16) & 0x8000) as u16;
    let exp = ((b >> 23) & 0xFF) as i32;
    let man = b & 0x7F_FFFF;
    if exp == 0xFF {
        return sign | 0x7C00 | if man != 0 { 0x200 } else { 0 };
    }
    let e = exp - 127 + 15;
    if e >= 31 {
        return sign | 0x7C00;
    }
    if e <= 0 {
        if e < -10 {
            return sign;
        }
        return sign | ((man | 0x80_0000) >> (14 - e)) as u16;
    }
    sign | ((e as u16) << 10) | (man >> 13) as u16
}

impl Packed {
    /// `img` stored in `format` (0 UNORM8, 1 UNORM16, 2 half, 3 f32), or None when a value would
    /// not come back with the same bits (or nothing would be saved: colour f32).
    pub fn pack(img: &Image, format: u32) -> Option<Packed> {
        use rayon::prelude::*;
        if img.px.len() != img.w * img.h || (img.color && format >= 3) {
            return None;
        }
        let one = 1f32.to_bits();
        // gray images hold (g, g, g, 1)
        if !img.color && !img.px.par_iter().all(|p| p[1].to_bits() == p[0].to_bits() && p[2].to_bits() == p[0].to_bits() && p[3].to_bits() == one) {
            return None;
        }
        let data = match format {
            0 => PackedData::U8(Self::encode(img, |v| {
                let c = (v * 255.0).round();
                (c >= 0.0 && c <= 255.0 && (c as u8 as f32 / 255.0).to_bits() == v.to_bits()).then_some(c as u8)
            })?),
            1 => PackedData::U16(Self::encode(img, |v| {
                let c = (v * 65535.0).round();
                (c >= 0.0 && c <= 65535.0 && (c as u16 as f32 / 65535.0).to_bits() == v.to_bits()).then_some(c as u16)
            })?),
            2 => PackedData::F16(Self::encode(img, |v| {
                let h = f16_bits(v);
                (crate::ops::f16_to_f32(h).to_bits() == v.to_bits()).then_some(h)
            })?),
            _ => PackedData::F32(Self::encode(img, Some)?),
        };
        Some(Packed { w: img.w, h: img.h, color: img.color, data })
    }

    /// Every stored value (gray: one per pixel, colour: four) through `f`; None if any is None.
    fn encode<T: Send>(img: &Image, f: impl Fn(f32) -> Option<T> + Sync + Send) -> Option<Vec<T>> {
        use rayon::prelude::*;
        if img.color {
            img.px.par_iter().map(|p| Some([f(p[0])?, f(p[1])?, f(p[2])?, f(p[3])?])).collect::<Option<Vec<[T; 4]>>>().map(Vec::into_flattened)
        } else {
            img.px.par_iter().map(|p| f(p[0])).collect()
        }
    }

    pub fn expand(&self) -> Image {
        let px = match &self.data {
            PackedData::U8(d) => self.pixels(d, |c| c as f32 / 255.0),
            PackedData::U16(d) => self.pixels(d, |c| c as f32 / 65535.0),
            PackedData::F16(d) => self.pixels(d, crate::ops::f16_to_f32),
            PackedData::F32(d) => self.pixels(d, |v| v),
        };
        Image { w: self.w, h: self.h, color: self.color, px }
    }

    fn pixels<T: Copy + Sync>(&self, d: &[T], f: fn(T) -> f32) -> Vec<[f32; 4]> {
        use rayon::prelude::*;
        if self.color {
            d.par_chunks_exact(4).map(|c| [f(c[0]), f(c[1]), f(c[2]), f(c[3])]).collect()
        } else {
            d.par_iter().map(|&g| { let g = f(g); [g, g, g, 1.0] }).collect()
        }
    }

}

/// A node result held in less memory than an `Image`: one value, or its storage format.
#[derive(Clone, Debug)]
pub enum Compact {
    Uniform(Uniform),
    Packed(Packed),
}

impl Compact {
    pub fn expand(&self) -> Image {
        match self {
            Compact::Uniform(u) => u.expand(),
            Compact::Packed(p) => p.expand(),
        }
    }
}

#[inline(always)]
fn wrap_coord(v: i64, n: usize, wrap: bool) -> usize {
    if wrap {
        if n.is_power_of_two() {
            (v as usize) & (n - 1)
        } else {
            v.rem_euclid(n as i64) as usize
        }
    } else {
        v.clamp(0, n as i64 - 1) as usize
    }
}

#[inline(always)]
fn next_coord(cur: usize, raw: i64, n: usize, wrap: bool) -> usize {
    if wrap {
        let next = cur + 1;
        if next < n { next } else { 0 }
    } else {
        (raw + 1).clamp(0, n as i64 - 1) as usize
    }
}

#[inline(always)]
fn quantize_pixel(p: [f32; 4], color: bool, format: u32) -> [f32; 4] {
    match format {
        0 => {
            if color {
                p.map(|v| unorm(v, 8) as f32 / 255.0)
            } else {
                let g = unorm(p[0], 8) as f32 / 255.0;
                [g, g, g, 1.0]
            }
        }
        1 => {
            if color {
                p.map(|v| unorm(v, 16) as f32 / 65535.0)
            } else {
                let g = unorm(p[0], 16) as f32 / 65535.0;
                [g, g, g, 1.0]
            }
        }
        2 => {
            if color {
                p.map(half)
            } else {
                let g = half(p[0]);
                [g, g, g, 1.0]
            }
        }
        _ => {
            if color {
                p
            } else {
                let g = p[0];
                [g, g, g, 1.0]
            }
        }
    }
}

impl Image {
    pub fn new(w: usize, h: usize, color: bool, fill: [f32; 4]) -> Image {
        Image { w, h, color, px: vec![fill; w * h] }
    }

    /// Allocates pixel storage without zero-filling; caller must initialize every element before reading.
    pub(crate) unsafe fn new_uninit(w: usize, h: usize, color: bool) -> Image {
        let len = w * h;
        let mut px = Vec::with_capacity(len);
        // SAFETY: `[f32; 4]` is `Copy`; caller guarantees full initialization before any read.
        unsafe { px.set_len(len) };
        Image { w, h, color, px }
    }

    /// The image as a `Uniform` when every pixel has exactly the bits of the first one.
    pub fn as_uniform(&self) -> Option<Uniform> {
        let first = self.px.first()?.map(f32::to_bits);
        if self.px.len() != self.w * self.h {
            return None;
        }
        let same = if self.px.len() >= 16_384 {
            use rayon::prelude::*;
            self.px.par_iter().all(|p| p.map(f32::to_bits) == first)
        } else {
            self.px.iter().all(|p| p.map(f32::to_bits) == first)
        };
        if !same {
            return None;
        }
        Some(Uniform { w: self.w, h: self.h, color: self.color, px: self.px[0] })
    }

    #[inline(always)]
    pub fn gray(v: f32) -> [f32; 4] {
        [v, v, v, 1.0]
    }

    #[inline(always)]
    pub fn at(&self, x: usize, y: usize) -> [f32; 4] {
        self.px[y * self.w + x]
    }

    /// Pixel (x, y) with wrapping (tile) or clamping per axis.
    #[inline(always)]
    pub fn fetch(&self, x: i64, y: i64, wrap: (bool, bool)) -> [f32; 4] {
        let fx = wrap_coord(x, self.w, wrap.0);
        let fy = wrap_coord(y, self.h, wrap.1);
        self.px[fy * self.w + fx]
    }

    /// Bilinear sample at uv in [0, 1]² (pixel centres at (x + 0.5) / w).
    #[inline(always)]
    pub fn bilinear(&self, u: f32, v: f32, wrap: (bool, bool)) -> [f32; 4] {
        // the GPU's texture unit rounds bilinear weights to 1/256 (directional motion blur, FX-Map
        // image patterns, normals, warps: NOTES "sdrt semantics")
        self.bilinear_256(u, v, wrap)
    }

    /// Bilinear sample with exact (float) weights.
    #[inline]
    pub fn bilinear_exact(&self, u: f32, v: f32, wrap: (bool, bool)) -> [f32; 4] {
        let x = u * self.w as f32 - 0.5;
        let y = v * self.h as f32 - 0.5;
        let (x0, y0) = (x.floor(), y.floor());
        let (fx, fy) = (x - x0, y - y0);
        let (x0, y0) = (x0 as i64, y0 as i64);
        let fx0 = wrap_coord(x0, self.w, wrap.0);
        let fx1 = next_coord(fx0, x0, self.w, wrap.0);
        let fy0 = wrap_coord(y0, self.h, wrap.1);
        let fy1 = next_coord(fy0, y0, self.h, wrap.1);
        let r0 = fy0 * self.w;
        let r1 = fy1 * self.w;
        if !self.color {
            let a = self.px[r0 + fx0][0];
            let b = self.px[r0 + fx1][0];
            let c = self.px[r1 + fx0][0];
            let d = self.px[r1 + fx1][0];
            let top = a + (b - a) * fx;
            let bot = c + (d - c) * fx;
            let g = top + (bot - top) * fy;
            return [g, g, g, 1.0];
        }
        let a = self.px[r0 + fx0];
        let b = self.px[r0 + fx1];
        let c = self.px[r1 + fx0];
        let d = self.px[r1 + fx1];
        let mut o = [0.0; 4];
        for k in 0..4 {
            let top = a[k] + (b[k] - a[k]) * fx;
            let bot = c[k] + (d[k] - c[k]) * fx;
            o[k] = top + (bot - top) * fy;
        }
        o
    }

    /// Bilinear sample whose interpolation fractions use the GPU texture
    /// unit's measured 8-bit fixed-point precision.  Coordinates themselves
    /// remain floating point; only fx/fy are rounded to nearest 1/256.
    #[inline]
    pub fn bilinear_256(&self, u: f32, v: f32, wrap: (bool, bool)) -> [f32; 4] {
        let x = u * self.w as f32 - 0.5;
        let y = v * self.h as f32 - 0.5;
        let (x0, y0) = (x.floor(), y.floor());
        let fx = ((x - x0) * 256.0).round() / 256.0;
        let fy = ((y - y0) * 256.0).round() / 256.0;
        let (x0, y0) = (x0 as i64, y0 as i64);
        let fx0 = wrap_coord(x0, self.w, wrap.0);
        let fx1 = next_coord(fx0, x0, self.w, wrap.0);
        let fy0 = wrap_coord(y0, self.h, wrap.1);
        let fy1 = next_coord(fy0, y0, self.h, wrap.1);
        let r0 = fy0 * self.w;
        let r1 = fy1 * self.w;
        if !self.color {
            let a = self.px[r0 + fx0][0];
            let b = self.px[r0 + fx1][0];
            let c = self.px[r1 + fx0][0];
            let d = self.px[r1 + fx1][0];
            let top = a + (b - a) * fx;
            let bot = c + (d - c) * fx;
            let g = top + (bot - top) * fy;
            return [g, g, g, 1.0];
        }
        let a = self.px[r0 + fx0];
        let b = self.px[r0 + fx1];
        let c = self.px[r1 + fx0];
        let d = self.px[r1 + fx1];
        let mut o = [0.0; 4];
        for k in 0..4 {
            let top = a[k] + (b[k] - a[k]) * fx;
            let bot = c[k] + (d[k] - c[k]) * fx;
            o[k] = top + (bot - top) * fy;
        }
        o
    }

    /// Texel (x, y): wrapped on tiled axes, `border` past the edge of the others.
    /// `border` None clamps to the edge texel.
    #[inline(always)]
    fn fetch_or(&self, x: i64, y: i64, wrap: (bool, bool), border: Option<[f32; 4]>) -> [f32; 4] {
        let (w, h) = (self.w as i64, self.h as i64);
        if (!wrap.0 && (x < 0 || x >= w)) || (!wrap.1 && (y < 0 || y >= h)) {
            if let Some(b) = border { return b; }
            return self.fetch(x, y, wrap);
        }
        let fx = wrap_coord(x, self.w, true);
        let fy = wrap_coord(y, self.h, true);
        self.px[fy * self.w + fx]
    }

    /// Bilinear (1/256 weights, as bilinear_256) whose texels past a non-tiled edge are `border`
    /// (a GPU border colour): the transformation node at mip level ≥ 1 blends its edge texels with
    /// the matte (redbrickbuilding node 5: weights 0.25 / 0.125 exactly as the border texel's).
    #[inline]
    pub fn bilinear_or(&self, u: f32, v: f32, wrap: (bool, bool), border: Option<[f32; 4]>, format: u32) -> [f32; 4] {
        let x = u * self.w as f32 - 0.5;
        let y = v * self.h as f32 - 0.5;
        let (x0, y0) = (x.floor(), y.floor());
        let fx = ((x - x0) * 256.0).round() / 256.0;
        let fy = ((y - y0) * 256.0).round() / 256.0;
        let (x0, y0) = (x0 as i64, y0 as i64);
        let (a, b, c, d) = if border.is_none() {
            let fx0 = wrap_coord(x0, self.w, wrap.0);
            let fx1 = next_coord(fx0, x0, self.w, wrap.0);
            let fy0 = wrap_coord(y0, self.h, wrap.1);
            let fy1 = next_coord(fy0, y0, self.h, wrap.1);
            let r0 = fy0 * self.w;
            let r1 = fy1 * self.w;
            (self.px[r0 + fx0], self.px[r0 + fx1], self.px[r1 + fx0], self.px[r1 + fx1])
        } else {
            (
                self.fetch_or(x0, y0, wrap, border),
                self.fetch_or(x0 + 1, y0, wrap, border),
                self.fetch_or(x0, y0 + 1, wrap, border),
                self.fetch_or(x0 + 1, y0 + 1, wrap, border),
            )
        };
        // the cross weight rounds to 1/256 too, the others follow from it (as bilinear_border;
        // xfmag.py: the corner alpha 0.926² → 0.855)
        let cross = (fx * fy * 256.0).round() / 256.0;
        let wt = [1.0 - fx - fy + cross, fx - cross, fy - cross, cross];
        if !self.color {
            if format <= 1 {
                let w0 = (wt[0] * 256.0) as u32;
                let w1 = (wt[1] * 256.0) as u32;
                let w2 = (wt[2] * 256.0) as u32;
                let w3 = (wt[3] * 256.0) as u32;
                let g_sum = (a[0] * 65535.0).round() as u32 * w0
                    + (b[0] * 65535.0).round() as u32 * w1
                    + (c[0] * 65535.0).round() as u32 * w2
                    + (d[0] * 65535.0).round() as u32 * w3;
                let g = ((g_sum + 128) >> 8) as f32 / 65535.0;
                let al = if border.is_none() {
                    1.0
                } else {
                    let a_sum = (a[3] * 65535.0).round() as u32 * w0
                        + (b[3] * 65535.0).round() as u32 * w1
                        + (c[3] * 65535.0).round() as u32 * w2
                        + (d[3] * 65535.0).round() as u32 * w3;
                    ((a_sum + 128) >> 8) as f32 / 65535.0
                };
                return [g, g, g, al];
            } else {
                let g = a[0] * wt[0] + b[0] * wt[1] + c[0] * wt[2] + d[0] * wt[3];
                let al = if border.is_none() {
                    1.0
                } else {
                    a[3] * wt[0] + b[3] * wt[1] + c[3] * wt[2] + d[3] * wt[3]
                };
                return [g, g, g, al];
            }
        }
        if format <= 1 {
            // UNORM sources interpolate in 16-bit integers, ties up (as bilinear_border;
            // xfcross.py: 8- and 16-bit sources were one code low with float weights)
            let w0 = (wt[0] * 256.0) as u32;
            let w1 = (wt[1] * 256.0) as u32;
            let w2 = (wt[2] * 256.0) as u32;
            let w3 = (wt[3] * 256.0) as u32;
            let mut o = [0.0; 4];
            for k in 0..4 {
                let sum = (a[k] * 65535.0).round() as u32 * w0
                    + (b[k] * 65535.0).round() as u32 * w1
                    + (c[k] * 65535.0).round() as u32 * w2
                    + (d[k] * 65535.0).round() as u32 * w3;
                o[k] = ((sum + 128) >> 8) as f32 / 65535.0;
            }
            o
        } else {
            let mut o = [0.0; 4];
            for k in 0..4 {
                o[k] = a[k] * wt[0] + b[k] * wt[1] + c[k] * wt[2] + d[k] * wt[3];
            }
            o
        }
    }

    /// Texel (x, y), transparent black outside the image (a texture with a zero border colour).
    #[inline(always)]
    fn fetch_border(&self, x: i64, y: i64) -> [f32; 4] {
        if x < 0 || y < 0 || x >= self.w as i64 || y >= self.h as i64 {
            return [0.0; 4];
        }
        let p = self.px[y as usize * self.w + x as usize];
        if self.color { p } else { [p[0], p[0], p[0], 1.0] }
    }

    /// FX-Map image sampling against a transparent black border. Fractional coordinates and the
    /// cross term use 8 fractional bits; derive the other three weights from the cross term so
    /// their sum and both marginals stay exact. Independently rounding all four weights is wrong
    /// at ties. Measured with parity-basis images in scratch/fx_polish/weight_probe.py.
    #[inline]
    pub fn bilinear_border(&self, u: f32, v: f32, format: u32) -> [f32; 4] {
        let x = u * self.w as f32 - 0.5;
        let y = v * self.h as f32 - 0.5;
        let (x0, y0) = (x.floor(), y.floor());
        let fx = ((x - x0) * 256.0).round() / 256.0;
        let fy = ((y - y0) * 256.0).round() / 256.0;
        let (x0, y0) = (x0 as i64, y0 as i64);
        let inside = x0 >= 0 && y0 >= 0 && x0 + 1 < self.w as i64 && y0 + 1 < self.h as i64;
        let cross = (fx * fy * 256.0).round() / 256.0;
        let weights = [1.0 - fx - fy + cross, fx - cross, fy - cross, cross];
        if !self.color {
            let (a0, b0, c0, d0, aa, ba, ca, da) = if inside {
                let r0 = y0 as usize * self.w + x0 as usize;
                let r1 = r0 + self.w;
                (self.px[r0][0], self.px[r0 + 1][0], self.px[r1][0], self.px[r1 + 1][0], 1.0, 1.0, 1.0, 1.0)
            } else {
                let a = self.fetch_border(x0, y0);
                let b = self.fetch_border(x0 + 1, y0);
                let c = self.fetch_border(x0, y0 + 1);
                let d = self.fetch_border(x0 + 1, y0 + 1);
                (a[0], b[0], c[0], d[0], a[3], b[3], c[3], d[3])
            };
            if format <= 1 {
                let w0 = (weights[0] * 256.0) as u32;
                let w1 = (weights[1] * 256.0) as u32;
                let w2 = (weights[2] * 256.0) as u32;
                let w3 = (weights[3] * 256.0) as u32;
                let g_sum = (a0 * 65535.0).round() as u32 * w0
                    + (b0 * 65535.0).round() as u32 * w1
                    + (c0 * 65535.0).round() as u32 * w2
                    + (d0 * 65535.0).round() as u32 * w3;
                let g = ((g_sum + 128) >> 8) as f32 / 65535.0;
                let al = if inside {
                    1.0
                } else {
                    let a_sum = (aa * 65535.0).round() as u32 * w0
                        + (ba * 65535.0).round() as u32 * w1
                        + (ca * 65535.0).round() as u32 * w2
                        + (da * 65535.0).round() as u32 * w3;
                    ((a_sum + 128) >> 8) as f32 / 65535.0
                };
                return [g, g, g, al];
            } else {
                let mut g = a0 * weights[0] + b0 * weights[1] + c0 * weights[2] + d0 * weights[3];
                let mut al = if inside { 1.0 } else { aa * weights[0] + ba * weights[1] + ca * weights[2] + da * weights[3] };
                if format == 2 {
                    g = half_sample(g);
                    if !inside { al = half_sample(al); }
                }
                return [g, g, g, al];
            }
        }
        let (a, b, c, d) = if inside {
            let r0 = y0 as usize * self.w + x0 as usize;
            let r1 = r0 + self.w;
            (self.px[r0], self.px[r0 + 1], self.px[r1], self.px[r1 + 1])
        } else {
            (
                self.fetch_border(x0, y0),
                self.fetch_border(x0 + 1, y0),
                self.fetch_border(x0, y0 + 1),
                self.fetch_border(x0 + 1, y0 + 1),
            )
        };
        let mut o = [0.0; 4];
        if format <= 1 {
            // UNORM inputs interpolate in 16-bit integer space, with ties up. Integer
            // arithmetic also prevents f32 accumulation from changing those ties.
            let w0 = (weights[0] * 256.0) as u32;
            let w1 = (weights[1] * 256.0) as u32;
            let w2 = (weights[2] * 256.0) as u32;
            let w3 = (weights[3] * 256.0) as u32;
            for k in 0..4 {
                let sum = (a[k] * 65535.0).round() as u32 * w0
                    + (b[k] * 65535.0).round() as u32 * w1
                    + (c[k] * 65535.0).round() as u32 * w2
                    + (d[k] * 65535.0).round() as u32 * w3;
                o[k] = ((sum + 128) >> 8) as f32 / 65535.0;
            }
        } else if format == 2 {
            for k in 0..4 {
                o[k] = half_sample(a[k] * weights[0] + b[k] * weights[1] + c[k] * weights[2] + d[k] * weights[3]);
            }
        } else {
            for k in 0..4 {
                o[k] = a[k] * weights[0] + b[k] * weights[1] + c[k] * weights[2] + d[k] * weights[3];
            }
        }
        o
    }

    #[inline(always)]
    pub fn nearest_border(&self, u: f32, v: f32) -> [f32; 4] {
        self.fetch_border((u * self.w as f32).floor() as i64, (v * self.h as f32).floor() as i64)
    }

    #[inline(always)]
    pub fn nearest(&self, u: f32, v: f32, wrap: (bool, bool)) -> [f32; 4] {
        self.fetch((u * self.w as f32).floor() as i64, (v * self.h as f32).floor() as i64, wrap)
    }

    /// Transformation halvings sample UNORM sources in 16-bit integer space before
    /// storing the result. An 8-bit target still uses its normal storage quantization.
    pub fn downsample_axes_sampled(&self, along_x: bool, along_y: bool, format: u32, source_format: u32) -> Image {
        use rayon::prelude::*;
        let (nx, ny) = (1 + along_x as usize, 1 + along_y as usize);
        let (w, h) = (self.w / nx, self.h / ny);
        // SAFETY: every pixel in `o.px` is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, self.color) };
        // 16-bit halvings: the integer average of the stored codes, ties up, as the GPU's mip
        // generator (rock-basket-wave-pavement 701: 1,0,1,0 → 32768, the fixed-point rule gave 32767
        // and a `> 0.5` in PP 702 flipped 576 pixels). 8-bit keeps the fixed-point rule (abs034).
        let ds_int = format == 1;
        let tex16 = format == 0 && source_format <= 1;
        let color = self.color;
        let count_f = (nx * ny) as f32;
        let count_u = (nx * ny) as u32;
        o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
            let sy0 = y * ny;
            if ds_int || tex16 {
                // integer average of the stored codes, ties up (a GPU mip generator)
                let m = if format == 0 && !tex16 { 255.0 } else { 65535.0 };
                let half_n = count_u / 2;
                for (x, dst) in row.iter_mut().enumerate() {
                    let sx0 = x * nx;
                    if color {
                        let mut sum = [0u32; 4];
                        for dy in 0..ny {
                            let r = (sy0 + dy) * self.w + sx0;
                            for dx in 0..nx {
                                let p = self.px[r + dx];
                                for c in 0..4 { sum[c] += (p[c].clamp(0.0, 1.0) * m).round() as u32; }
                            }
                        }
                        *dst = quantize_pixel(sum.map(|t| ((t + half_n) / count_u) as f32 / m), true, format);
                    } else {
                        let mut sum = 0u32;
                        for dy in 0..ny {
                            let r = (sy0 + dy) * self.w + sx0;
                            for dx in 0..nx {
                                sum += (self.px[r + dx][0].clamp(0.0, 1.0) * m).round() as u32;
                            }
                        }
                        let g = ((sum + half_n) / count_u) as f32 / m;
                        *dst = quantize_pixel([g, g, g, 1.0], false, format);
                    }
                }
            } else {
                for (x, dst) in row.iter_mut().enumerate() {
                    let sx0 = x * nx;
                    if color {
                        let mut acc = [0.0f32; 4];
                        for dy in 0..ny {
                            let r = (sy0 + dy) * self.w + sx0;
                            for dx in 0..nx {
                                let p = self.px[r + dx];
                                for c in 0..4 { acc[c] += p[c]; }
                            }
                        }
                        *dst = quantize_pixel(acc.map(|a| a / count_f), true, format);
                    } else {
                        let mut acc = 0.0f32;
                        for dy in 0..ny {
                            let r = (sy0 + dy) * self.w + sx0;
                            for dx in 0..nx {
                                acc += self.px[r + dx][0];
                            }
                        }
                        let g = acc / count_f;
                        *dst = quantize_pixel([g, g, g, 1.0], false, format);
                    }
                }
            }
        });
        o
    }

    /// Twice the size along the chosen axes, the texture unit's bilinear (edges clamped, UNORM
    /// formats ≤ 1 interpolated in 16-bit integers) at the new pixel centres.
    pub fn upsample_axes_fmt(&self, along_x: bool, along_y: bool, wrap: (bool, bool), format: u32) -> Image {
        use rayon::prelude::*;
        let (w, h) = (self.w << along_x as usize, self.h << along_y as usize);
        // SAFETY: every pixel in `o.px` is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, self.color) };
        o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
            let v = (y as f32 + 0.5) / h as f32;
            for (x, q) in row.iter_mut().enumerate() {
                *q = self.bilinear_or((x as f32 + 0.5) / w as f32, v, wrap, None, format);
            }
        });
        o
    }

    /// Resample to another size by bilinear sampling at the new pixel centres.
    pub fn resized(&self, w: usize, h: usize) -> Image {
        self.resized_fmt(w, h, 3)
    }

    /// Resample to another size in the source's texture format (UNORM formats ≤ 1 interpolate in
    /// 16-bit integers with coupled 1/256 weights, as the GPU texture unit).
    pub fn resized_fmt(&self, w: usize, h: usize, format: u32) -> Image {
        use rayon::prelude::*;
        if (w, h) == (self.w, self.h) {
            return self.clone();
        }
        // SAFETY: every pixel in `o.px` is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, self.color) };
        // an input of another size is resampled with its edges clamped (waterdamagedconcrete blends
        // 101/166/231/294 and feathergen 395: edge pixels 0.013–0.03 off with wrap, exact with clamp).
        let wrap = (false, false);
        let use_tex = format <= 1;
        o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
            let v = (y as f32 + 0.5) / h as f32;
            if use_tex {
                for (x, dst) in row.iter_mut().enumerate() {
                    *dst = self.bilinear_or((x as f32 + 0.5) / w as f32, v, wrap, None, 1);
                }
            } else {
                for (x, dst) in row.iter_mut().enumerate() {
                    *dst = self.bilinear((x as f32 + 0.5) / w as f32, v, wrap);
                }
            }
        });
        o
    }

    /// Store as the node's format would: 8-bit, 16-bit, half or float. Grayscale keeps one value.
    pub fn quantize(&mut self, format: u32) {
        let color = self.color;
        if format >= 3 && color {
            return;
        }
        let apply_slice = |slice: &mut [[f32; 4]]| match (format, color) {
            (0, true) => {
                for p in slice {
                    *p = p.map(|v| unorm(v, 8) as f32 / 255.0);
                }
            }
            (0, false) => {
                for p in slice {
                    let g = unorm(p[0], 8) as f32 / 255.0;
                    *p = [g, g, g, 1.0];
                }
            }
            (1, true) => {
                for p in slice {
                    *p = p.map(|v| unorm(v, 16) as f32 / 65535.0);
                }
            }
            (1, false) => {
                for p in slice {
                    let g = unorm(p[0], 16) as f32 / 65535.0;
                    *p = [g, g, g, 1.0];
                }
            }
            (2, true) => {
                for p in slice {
                    *p = p.map(half);
                }
            }
            (2, false) => {
                for p in slice {
                    let g = half(p[0]);
                    *p = [g, g, g, 1.0];
                }
            }
            (_, false) => {
                for p in slice {
                    let g = p[0];
                    *p = [g, g, g, 1.0];
                }
            }
            (_, true) => {}
        };
        if self.px.len() >= 16_384 {
            use rayon::prelude::*;
            self.px.par_chunks_mut(16_384).for_each(apply_slice);
        } else {
            apply_slice(&mut self.px);
        }
    }
}

/// Float to an n-bit integer as SD stores it (measured with sbsrender for 8 and 16 bits): through a
/// fixed point of n + 4 bits, truncated, then rounded with ties down.
pub fn unorm(v: f32, bits: u32) -> u32 {
    let k = bits + 4;
    let i = (v.clamp(0.0, 1.0) as f64 * (1u64 << k) as f64).floor() as u64;
    ((i * ((1u64 << bits) - 1) + (1u64 << (k - 1)) - 1) >> k) as u32
}

/// A mip chain: level 0 is the image; each next level averages 2×2 pixels of the previous one and
/// is stored in `format` before the next is built (8-bit: 97.5% exact against sbsrender, the rest
/// ±1/255 where both levels round exact ties).
/// The mip chain of `img` (level 0 is a copy).
pub fn mips(img: &Image, format: u32) -> Vec<Image> {
    let mut v = vec![img.clone()];
    while v.last().unwrap().w > 1 || v.last().unwrap().h > 1 {
        let o = mip_level(v.last().unwrap(), format);
        v.push(o);
    }
    v
}

/// The mip chain of `img` with level 0 the image itself (no copy of the largest level).
pub fn mips_shared(img: std::sync::Arc<Image>, format: u32) -> Vec<std::sync::Arc<Image>> {
    let mut v = vec![img];
    while v.last().unwrap().w > 1 || v.last().unwrap().h > 1 {
        let o = mip_level(v.last().unwrap(), format);
        v.push(std::sync::Arc::new(o));
    }
    v
}

/// The next mip level of `s`.
fn mip_level(s: &Image, format: u32) -> Image {
    // UNORM mip levels: the integer average of the four texels with ties up, as the GPU's mip
    // generator (quickpavement 269: a 2× minified nearest transformation was one code off; the chain
    // 271 → 274 → steep gradient maps 278/758/1245: 0.122 → exact).
    // 8-bit levels: the float average stored with the fixed-point rule — rock_walkway 656…703,
    // red_brick_v1 826, beef-jerky 1113/1119 (8-bit chains down to 1×1, 2/255 off with integer
    // averages) exact.
    let int_mips = format == 1;
    let (w, h) = ((s.w / 2).max(1), (s.h / 2).max(1));
    let (nx, ny) = (s.w / w, s.h / h);
    // SAFETY: every pixel in `o.px` is written in `par_chunks_mut` below.
    let mut o = unsafe { Image::new_uninit(w, h, s.color) };
    let color = s.color;
    let count_f = (nx * ny) as f32;
    let count_u = (nx * ny) as u32;
    use rayon::prelude::*;
    o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
        let sy0 = y * ny;
        if format <= 1 && int_mips {
            // UNORM levels: the texture unit's average of the integer texels, ties up
            let m = if format == 0 { 255.0 } else { 65535.0 };
            let half_n = count_u / 2;
            for (x, q) in row.iter_mut().enumerate() {
                let sx0 = x * nx;
                if color {
                    let mut sum = [0u32; 4];
                    for dy in 0..ny {
                        let r = (sy0 + dy) * s.w + sx0;
                        for dx in 0..nx {
                            let p = s.px[r + dx];
                            for c in 0..4 { sum[c] += (p[c].clamp(0.0, 1.0) * m).round() as u32; }
                        }
                    }
                    *q = quantize_pixel(sum.map(|t| ((t + half_n) / count_u) as f32 / m), true, format);
                } else {
                    let mut sum = 0u32;
                    for dy in 0..ny {
                        let r = (sy0 + dy) * s.w + sx0;
                        for dx in 0..nx {
                            sum += (s.px[r + dx][0].clamp(0.0, 1.0) * m).round() as u32;
                        }
                    }
                    let g = ((sum + half_n) / count_u) as f32 / m;
                    *q = quantize_pixel([g, g, g, 1.0], false, format);
                }
            }
        } else {
            for (x, q) in row.iter_mut().enumerate() {
                let sx0 = x * nx;
                if color {
                    let mut acc = [0.0f32; 4];
                    for dy in 0..ny {
                        let r = (sy0 + dy) * s.w + sx0;
                        for dx in 0..nx {
                            let p = s.px[r + dx];
                            for c in 0..4 { acc[c] += p[c]; }
                        }
                    }
                    *q = quantize_pixel(acc.map(|a| a / count_f), true, format);
                } else {
                    let mut acc = 0.0f32;
                    for dy in 0..ny {
                        let r = (sy0 + dy) * s.w + sx0;
                        for dx in 0..nx {
                            acc += s.px[r + dx][0];
                        }
                    }
                    let g = acc / count_f;
                    *q = quantize_pixel([g, g, g, 1.0], false, format);
                }
            }
        }
    });
    o
}

/// Transformation-specific mip generation. An 8-bit level reads UNORM texels via
/// a 16-bit rounded average, then quantizes to UNORM8 (strict_xf/probe/edges.sbsar).
/// Other mip consumers retain their independently measured rules.
pub fn transform_mips(img: &Image, format: u32, source_format: u32) -> Vec<Image> {
    if format != 0 {
        return mips(img, format);
    }
    let mut v = vec![img.clone()];
    let mut sf = source_format;
    while v.last().unwrap().w > 1 || v.last().unwrap().h > 1 {
        let s = v.last().unwrap();
        let next = s.downsample_axes_sampled(s.w > 1, s.h > 1, format, sf);
        v.push(next);
        sf = format;
    }
    v
}

/// Round to the nearest IEEE half float.
pub fn half(v: f32) -> f32 {
    if !v.is_finite() {
        return v;
    }
    let b = v.to_bits();
    let sign = b & 0x8000_0000;
    let exp = ((b >> 23) & 0xFF) as i32 - 127;
    if exp > 15 {
        return f32::from_bits(sign | 0x477F_E000); // 65504
    }
    if exp < -24 {
        return f32::from_bits(sign);
    }
    // keep 10 mantissa bits (fewer for subnormal halves), round to nearest even
    let keep = if exp < -14 { 10 - (-14 - exp) } else { 10 };
    let drop = 23 - keep;
    let m = b & ((1 << drop) - 1);
    let mut r = b - m;
    let half_ulp = 1u32 << (drop - 1);
    if m > half_ulp || (m == half_ulp && (r >> drop) & 1 == 1) {
        r += 1 << drop;
    }
    f32::from_bits(r)
}

/// The half-float texture sampler rounds ties away from zero, unlike storage. This removes most
/// half-input errors; its internal mixed-exponent precision remains open (half_ties.py).
fn half_sample(v: f32) -> f32 {
    if !v.is_finite() { return v; }
    let bits = v.to_bits();
    let sign = bits & 0x8000_0000;
    let exponent = ((bits >> 23) & 255) as i32 - 127;
    if exponent > 15 { return f32::from_bits(sign | 0x477f_e000); }
    if exponent < -25 { return f32::from_bits(sign); }
    if exponent == -25 { return f32::from_bits(sign | (103 << 23)); }
    let keep = if exponent < -14 { 10 - (-14 - exponent) } else { 10 };
    let drop = 23 - keep;
    let rounded = (bits + (1 << (drop - 1))) & !((1 << drop) - 1);
    f32::from_bits(rounded)
}

/// Round toward zero when storing a gray half-float FX-Map target.
pub fn half_trunc(v: f32) -> f32 {
    if !v.is_finite() { return v; }
    let bits = v.to_bits();
    let sign = bits & 0x8000_0000;
    let exponent = ((bits >> 23) & 255) as i32 - 127;
    if exponent > 15 { return f32::from_bits(sign | 0x477f_e000); }
    if exponent < -24 { return f32::from_bits(sign); }
    let keep = if exponent < -14 { 10 - (-14 - exponent) } else { 10 };
    f32::from_bits(bits & !((1 << (23 - keep)) - 1))
}
