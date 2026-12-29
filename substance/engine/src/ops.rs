//! Executing a program node by node. Each op follows research/sbsar/NOTES.md; formulas that are
//! not measured yet are marked TODO and listed by `Runtime::unsupported`.

use std::collections::HashMap;

use crate::image::Image;
use crate::program::{Node, Program, Slot};
use crate::vm::{Env, Eval, Func, Value};

const NODE_A: u32 = 16294893;
const NODE_C: u32 = 10493233;
pub const QUAD_A: u32 = 3626811;
pub const QUAD_C: u32 = 51137;
const M24: u32 = 0xFF_FFFF;



/// The largest image a node may have (8192 x 8192): what is larger comes from a damaged file.
const MAX_PIXELS: usize = 1 << 26;

pub struct Runtime<'p> {
    pub p: &'p Program,
    pub inputs: HashMap<u32, Value>,
    /// String inputs (interface type 6) by uid: the XML default, or --set (a text node's string).
    pub strings: HashMap<u32, String>,
    /// Image inputs (interface type 5) supplied by the caller, by input uid: the op 0x20 nodes
    /// that read a graph input use them (`set_image`); unset inputs use the XML/program default.
    pub image_inputs: HashMap<u32, (std::sync::Arc<Image>, u32)>,
    pub images: Vec<Option<std::sync::Arc<Image>>>,
    /// Results held compactly (`images[k]` is then `None`): one value, or the node's storage
    /// format. Expanded into `images` only while a node that reads them runs (`expand_inputs`),
    /// and for outputs.
    pub compact: Vec<Option<crate::image::Compact>>,
    /// Inputs expanded from `compact` for the node being run, dropped again after it.
    expanded: Vec<usize>,
    pub vp: HashMap<usize, Value>,
    /// value-processor output slots (op 6's second operand) → value
    pub vp_slots: HashMap<u16, Value>,
    funcs: HashMap<usize, Func>,
    /// Nodes whose op (or a feature of it) is not implemented: index → reason.
    pub unsupported: Vec<(usize, String)>,
    /// Size of the node being run, for $size in its functions.
    pub cur_size: [f32; 2],
    mip_cache: HashMap<(usize, u32), std::sync::Arc<Vec<Image>>>,
    /// log2 size of every node as run (static, or from its size function).
    pub sizes: Vec<(u32, u32)>,
    /// Function variables of the node being run: its size, seed and parameter functions (and an
    /// FX-Map's tree, a pixel processor's pixels) share them, e.g. a size function sets the ROIs.
    pub node_vars: Vec<(u16, Value)>,
}

/// Environment of a node's parameter functions (evaluated once per node).
pub struct NodeEnv<'a> {
    pub rt: &'a Runtime<'a>,
    pub state: u32,
    pub pos: [f32; 2],
    pub number: f32,
    /// The node's size in pixels ($size; $sizelog2 from it).
    pub size: [f32; 2],
    /// A value processor's writes: (output slot, value).
    pub writes: Vec<(u16, Value)>,
    /// A value processor's image inputs (it samples them like a pixel processor) and their formats.
    pub srcs: Vec<std::sync::Arc<Image>>,
    /// A value processor: rand draws like a pixel processor's at $pos (0, 0) — Jenkins hash of
    /// (seed, 0, 0), then the pixel processor LCG (plaid-fabric-01 node 158, seeds 0 and 12345).
    pub vp: bool,
    /// The last sampler's filter operand (bit 1: edges clamped).
    pub filter: u16,
}

/// System variables every function context shares: 1 $size (pixels), 3 $sizelog2.
pub fn size_sysvar(index: u16, size: [f32; 2]) -> Option<Value> {
    match index {
        1 => Some(Value::float(&size)),
        3 => Some(Value::float(&[size[0].log2(), size[1].log2()])),
        _ => None,
    }
}

impl Env for NodeEnv<'_> {
    fn input(&self, uid: u32) -> Value {
        self.rt.input(uid)
    }
    fn sysvar(&self, index: u16) -> Value {
        if let Some(v) = size_sysvar(index, self.size) {
            return v;
        }
        match index {
            8 => Value::float(&self.pos),
            10 => Value::f1(self.number),
            _ => Value::f1(0.0),
        }
    }
    fn sample(&mut self, input: usize, pos: [f32; 2], color: bool, nearest: bool) -> [f32; 4] {
        // a value processor samples its inputs as a pixel processor does (raw_copper VP 241 reads a
        // 1×1 bounding box; returning 0 made VP 242 write NaN and PP 243 sample nonsense)
        let Some(img) = self.srcs.get(input) else { return [0.0; 4] };
        let wrap = if self.filter & 2 != 0 { (false, false) } else { (true, true) };
        // on the CPU like FX-Map functions: exact float weights
        let s = if nearest { img.nearest(pos[0], pos[1], wrap) }
            else { img.bilinear_exact(pos[0], pos[1], wrap) };
        if color || !img.color { s } else { let l = (s[0] + s[1] + s[2]) / 3.0; [l, l, l, 1.0] }
    }
    fn sample_filter(&mut self, filter: u16) {
        self.filter = filter;
    }
    fn vp_value(&self, node: usize) -> Value {
        self.rt.vp_slot(node)
    }
    fn write(&mut self, slot: u16, v: Value) {
        self.writes.push((slot, v));
    }
    fn rand(&mut self) -> f32 {
        if self.vp {
            self.state = (QUAD_A.wrapping_mul(self.state).wrapping_add(QUAD_C)) & M24;
            return (self.state >> 1) as f32 / 8388608.0;
        }
        self.state = (NODE_A.wrapping_mul(self.state).wrapping_add(NODE_C)) & M24;
        self.state as f32 / 16777216.0
    }
    fn cpu_trig(&self) -> bool {
        true
    }
}

/// Environment of a pixel processor's function, per pixel.
struct PixEnv<'a> {
    rt: &'a Runtime<'a>,
    size: [f32; 2],
    srcs: &'a [&'a Image],
    fmts: &'a [u32],
    wrap: (bool, bool),
    pos: [f32; 2],
    state: u32,
    written: Option<Value>,
    /// the last sampler's filter operand (bit 1: edges clamped)
    filter: u16,
}

impl Env for PixEnv<'_> {
    fn input(&self, uid: u32) -> Value {
        self.rt.input(uid)
    }
    fn sysvar(&self, index: u16) -> Value {
        if let Some(v) = size_sysvar(index, self.size) {
            return v;
        }
        match index {
            8 => Value::float(&self.pos),
            _ => Value::f1(0.0),
        }
    }
    fn sample(&mut self, input: usize, pos: [f32; 2], color: bool, nearest: bool) -> [f32; 4] {
        let Some(img) = self.srcs.get(input) else { return [0.0; 4] };
        // bilinear: the texture unit (coupled 1/256 weights; UNORM inputs in 16-bit integers)
        let wrap = if self.filter & 2 != 0 { (false, false) } else { self.wrap };
        let s = if nearest { img.nearest(pos[0], pos[1], wrap) } else { img.bilinear_or(pos[0], pos[1], wrap, None, self.fmts.get(input).copied().unwrap_or(3)) };
        if color || !img.color {
            s
        } else {
            // a color input: (r + g + b)/3, measured (lab/py/lumprobe.py)
            let l = (s[0] + s[1] + s[2]) / 3.0;
            [l, l, l, 1.0]
        }
    }
    fn vp_value(&self, node: usize) -> Value {
        self.rt.vp_slot(node)
    }
    fn sample_filter(&mut self, filter: u16) {
        self.filter = filter;
    }
    fn rand(&mut self) -> f32 {
        self.state = (QUAD_A.wrapping_mul(self.state).wrapping_add(QUAD_C)) & M24;
        (self.state >> 1) as f32 / 8388608.0
    }
    fn write(&mut self, _slot: u16, v: Value) {
        self.written = Some(v);
    }
}

/// A pixel processor's rand state at a pixel: Bob Jenkins' one-at-a-time hash of three 32-bit words,
/// the node seed and the float bits of $pos.x and $pos.y, masked to 24 bits (scratch/pp2/oat.py,
/// exact on every measured state, GPU and CPU engines; the CPU engine computes sides below 16 px as 16).
fn pixel_seed(seed: u32, pos: [f32; 2]) -> u32 {
    let mut h: u32 = 0;
    for w in [seed, pos[0].to_bits(), pos[1].to_bits()] {
        h = h.wrapping_add(w);
        h = h.wrapping_add(h << 10);
        h ^= h >> 6;
    }
    h = h.wrapping_add(h << 3);
    h ^= h >> 11;
    h = h.wrapping_add(h << 15);
    h & M24
}

fn floats(ws: &[u32]) -> Vec<f32> {
    ws.iter().map(|&w| f32::from_bits(w)).collect()
}

fn lerp(a: f32, b: f32, t: f32) -> f32 {
    a + (b - a) * t
}

thread_local! {
    /// Why the last `try_gpu` left its node to the CPU (`note_fallback`).
    static FALLBACK: std::cell::RefCell<Option<String>> = const { std::cell::RefCell::new(None) };
}

impl<'p> Runtime<'p> {
    pub fn new(p: &'p Program) -> Runtime<'p> {
        Runtime {
            p,
            inputs: p.defaults.clone(),
            strings: HashMap::new(),
            image_inputs: HashMap::new(),
            images: vec![None; p.nodes.len()],
            compact: vec![None; p.nodes.len()],
            expanded: Vec::new(),
            vp: HashMap::new(),
            vp_slots: HashMap::new(),
            funcs: HashMap::new(),
            unsupported: vec![],
            cur_size: [256.0, 256.0],
            mip_cache: HashMap::new(),
            sizes: p.nodes.iter().map(|n| n.log2).collect(),
            node_vars: Vec::new(),
        }
    }


    pub fn input(&self, uid: u32) -> Value {
        self.inputs.get(&uid).copied().unwrap_or(Value::int(&[0]))
    }

    pub fn func(&mut self, off: usize) -> Func {
        self.funcs.entry(off).or_insert_with(|| Func::decode(self.p, off)).clone()
    }

    fn seed(&mut self, n: &Node) -> u32 {
        match &n.seed {
            Slot::Const(w) => w[0],
            Slot::Fn(off) => {
                let f = self.func(*off);
                let mut vars = std::mem::take(&mut self.node_vars);
                let mut env = NodeEnv { rt: self, state: 0, pos: [0.5, 0.5], number: 0.0, size: [n.size().0 as f32, n.size().1 as f32], writes: Vec::new(), srcs: Vec::new(), vp: false, filter: 0 };
                let v = Eval::run_with_vars(&f, &mut env, &mut vars).iv()[0] as u32;
                self.node_vars = vars;
                v
            }
            _ => 0,
        }
    }

    /// A node-level parameter: constant, or its function evaluated with the node's random stream.
    pub fn param(&mut self, n: &Node, name: &str, seed: u32) -> Option<Vec<f32>> {
        self.slot(n.param(name), seed)
    }

    pub fn slot(&mut self, s: &Slot, seed: u32) -> Option<Vec<f32>> {
        match s {
            Slot::Const(w) => Some(floats(w)),
            Slot::Fn(off) => {
                let f = self.func(*off);
                let size = self.cur_size;
                let mut vars = std::mem::take(&mut self.node_vars);
                let mut env = NodeEnv { rt: self, state: seed & M24, pos: [0.5, 0.5], number: 0.0, size, writes: Vec::new(), srcs: Vec::new(), vp: false, filter: 0 };
                let v = Eval::run_with_vars(&f, &mut env, &mut vars);
                self.node_vars = vars;
                // always four components: a scalar (or nothing) where a vector is read broadcasts
                Some(if v.n() <= 1 { vec![v.fv()[0]; 4] } else { v.fv().to_vec() })
            }
            _ => None,
        }
    }

    /// Op 3 reads value-processor output slot k: the value a value processor wrote with
    /// write(value, k) (pine_wood_panel_v2: node 885 writes slot 12, read by FX-Map 886; the slots
    /// are not the value processors' ordinals, which coincided on cracks-cliff blend 73).
    pub fn vp_slot(&self, k: usize) -> Value {
        self.vp_slots.get(&(k as u16)).copied().unwrap_or(Value::f1(0.0))
    }

    /// The pixelsize slot (a scale of the intensity's pixel distances, per axis): constant,
    /// function (Adobe's materials use 0.1·2048/$size) or (1, 1).
    fn pixelsize(&mut self, n: &Node, seed: u32) -> (f32, f32) {
        let s = n.pixelsize.clone();
        match self.slot(&s, seed) {
            Some(v) => (v[0], v.get(1).copied().unwrap_or(v[0])),
            None => (1.0, 1.0),
        }
    }

    fn unsupported(&mut self, i: usize, why: impl Into<String>) {
        self.unsupported.push((i, why.into()));
    }

    fn img(&self, i: usize) -> &Image {
        self.images[i].as_ref().expect("input computed")
    }

    /// Input i at the node's size: borrowed when it already has it.
    /// (A shared handle: holding it does not borrow the runtime, so parameters can still be read.)
    fn input_at(&self, i: usize, w: usize, h: usize) -> std::sync::Arc<Image> {
        let im = self.images[i].as_ref().expect("input computed");
        if (im.w, im.h) == (w, h) { im.clone() } else { std::sync::Arc::new(im.resized(w, h)) }
    }

    /// Input i at the node's size, resampled in its texture format (UNORM formats ≤ 1 interpolate
    /// in 16-bit integers with coupled 1/256 weights, as the texture unit).
    fn input_at_fmt(&self, i: usize, w: usize, h: usize) -> std::sync::Arc<Image> {
        let im = self.images[i].as_ref().expect("input computed");
        if (im.w, im.h) == (w, h) { im.clone() } else { std::sync::Arc::new(im.resized_fmt(w, h, self.tex_format(i))) }
    }

    /// Node k's compact result as a full image in `images`: `temporary` for the node being run
    /// (dropped by `collapse_expanded`; identical uniforms share one expansion), else for good
    /// (an output).
    fn expand_compact(&mut self, k: usize, temporary: bool) {
        use crate::image::Compact;
        if k >= self.images.len() || self.images[k].is_some() {
            return;
        }
        let Some(c) = &self.compact[k] else { return };
        let shared = match c {
            Compact::Uniform(u) => self
                .expanded
                .iter()
                .find(|&&j| matches!(&self.compact[j], Some(Compact::Uniform(v)) if v.same(u)))
                .and_then(|&j| self.images[j].clone()),
            Compact::Packed(_) => None,
        };
        let img = shared.unwrap_or_else(|| std::sync::Arc::new(c.expand()));
        self.images[k] = Some(img);
        if temporary {
            self.expanded.push(k);
        }
    }

    fn collapse_expanded(&mut self) {
        for k in std::mem::take(&mut self.expanded) {
            if self.compact[k].is_some() {
                self.images[k] = None;
            }
        }
    }

    /// Drop node k's result (full or compact) from host memory.
    fn free_image(&mut self, k: usize) {
        self.images[k] = None;
        self.compact[k] = None;
    }


    /// Compute only what `targets` depend on and keep only their images.
    /// `progress` is told before each node how many of how many are done.
    pub fn run_for(&mut self, targets: &[usize], progress: &mut dyn FnMut(usize, usize)) {
        let n = self.p.nodes.len();
        // results of at least this many pixels are stored in their own format between nodes
        let pack_min: usize = 1 << 20;
        let node_srcs = |node: &Node| -> Vec<usize> {
            node.inputs.iter().copied().chain(node.params.iter().filter_map(|(_, s)| if let Slot::Input(k) = s { Some(*k) } else { None })).collect()
        };
        // only nodes the outputs depend on (sbsrender skips the rest too)
        let mut needed = vec![false; n];
        let mut stack: Vec<usize> = targets.to_vec();
        // value processors are read by functions (op 3) from anywhere: always run them, and what
        // they sample (raw_copper VP 241 reads node 240, which nothing else needed)
        stack.extend(self.p.nodes.iter().filter(|nd| nd.op == 0x28 && nd.flags >> 16 != 0).map(|nd| nd.index));
        while let Some(k) = stack.pop() {
            if k >= n || needed[k] {
                continue;
            }
            needed[k] = true;
            let node = &self.p.nodes[k];
            stack.extend(node.inputs.iter().copied().filter(|&j| j < n && !needed[j]));
            for (_, s) in &node.params {
                if let Slot::Input(j) = s {
                    if *j < n && !needed[*j] {
                        stack.push(*j);
                    }
                }
            }
        }
        // value processors are read by functions (op 3) from anywhere: always run them
        for (k, node) in self.p.nodes.iter().enumerate() {
            if node.op == 0x28 && node.flags >> 16 != 0 {
                needed[k] = true;
            }
        }
        let mut is_out = vec![false; n];
        for &k in targets { if k < n { is_out[k] = true; } }
        // last consumer of each image among the nodes that run
        let mut last_use = vec![usize::MAX; n];
        for node in self.p.nodes.iter().filter(|nd| needed[nd.index]) {
            for i in node.inputs.iter().copied().chain(node.params.iter().filter_map(|(_,s)|if let Slot::Input(k)=s {Some(*k)} else {None})) {
                if i<n {last_use[i]=node.index;}
            }
        }
        let steps = needed.iter().filter(|x| **x).count();
        let mut step = 0;
        for i in 0..n {
            if !needed[i] {
                continue;
            }
            progress(step, steps);
            step += 1;
            let node = self.p.nodes[i].clone();
            // an unconnected pixel-processor input (0xFFFFFFFF, v9: kachelboden 364/382) samples as
            // transparent black; any other input at or after the node is unsupported
            if node.inputs.iter().any(|&k| k >= i && !(k == 0xFFFF_FFFF && node.op & 0xFE == 0x28)) {
                self.unsupported(i, "input after the node");
                self.images[i] = Some(std::sync::Arc::new(Image::new(1, 1, node.color, [0.0; 4])));
                continue;
            }
            let mut node = node;
            self.node_vars.clear();
            if let Slot::Fn(off) = node.size {
                // the size function gives log2 (width, height), e.g. from $outputsize
                let f = self.func(off);
                let mut vars = Vec::new();
                // its rand draws from the node LCG started at the node's seed (lab/py/sizerand.py;
                // Adobe's noise pixel processors pick their random offset there)
                let seed = self.seed(&node);
                let mut env = NodeEnv { rt: self, state: seed & M24, pos: [0.5, 0.5], number: 0.0, size: [256.0, 256.0], writes: Vec::new(), srcs: Vec::new(), vp: false, filter: 0 };
                let v = Eval::run_with_vars(&f, &mut env, &mut vars).iv();
                self.node_vars = vars;
                node.log2 = (v[0].clamp(0, 13) as u32, v[1].clamp(0, 13) as u32);
                self.sizes[i] = node.log2;
            }
            let (w, h) = node.size();
            assert!(w * h <= MAX_PIXELS, "an image of {w} x {h} pixels");
            // compact inputs as full images while this node runs (on the GPU path, those already
            // resident there are not needed on the host; materialize expands them if they are)
            for k in node_srcs(&node) {
                self.expand_compact(k, true);
            }
            {
                // a result whose pixels are all one value is kept as that value, and a large one
                // read later than by the next node in its storage format; both only when they
                // expand back to identical bits (not outputs)
                let (w, h) = node.size();
                let collapsible = !is_out[i] && w * h > 1;
                if collapsible && node.op == 0x0C {
                    // a uniform colour: the value it would fill every pixel with, stored as such
                    let mut one = Image::new(1, 1, node.color, self.exec_uniform(&node));
                    one.quantize(node.format());
                    self.compact[i] = Some(crate::image::Compact::Uniform(crate::image::Uniform { w, h, color: node.color, px: one.px[0] }));
                } else {
                    let mut img = self.exec(&node);
                    img.quantize(node.format());
                    let big = img.w * img.h > 1;
                    let pack = collapsible && img.w * img.h >= pack_min && last_use[i] != usize::MAX && last_use[i] > i + 1;
                    let compact = if !collapsible || !big {
                        None
                    } else if let Some(u) = img.as_uniform() {
                        Some(crate::image::Compact::Uniform(u))
                    } else if pack {
                        crate::image::Packed::pack(&img, node.format()).map(crate::image::Compact::Packed)
                    } else {
                        None
                    };
                    match compact {
                        Some(c) => self.compact[i] = Some(c),
                        None => self.images[i] = Some(std::sync::Arc::new(img)),
                    }
                }
            }
            self.collapse_expanded();
            for k in node_srcs(&node) {
                if k < n && last_use[k] == i && !is_out[k] {
                    self.free_image(k);
                    self.mip_cache.retain(|&(id, _), _| id != k);
                }
            }
        }
    }

    /// The uniform colour node's (op 0x0c) fill value.
    fn uniform_color(&mut self, n: &Node, seed: u32) -> [f32; 4] {
        let v = self.param(n, "color", seed);
        if n.color {
            v.map_or([0.0, 0.0, 0.0, 1.0], |v| [v[0], v[1], v[2], v[3]])
        } else {
            Image::gray(v.map_or(0.0, |v| v[0]))
        }
    }

    /// `exec` of a uniform colour node without its pixels: the same steps, the fill value.
    fn exec_uniform(&mut self, n: &Node) -> [f32; 4] {
        let (w, h) = n.size();
        self.cur_size = [w as f32, h as f32];
        let seed = self.seed(n);
        self.uniform_color(n, seed)
    }

    fn exec(&mut self, n: &Node) -> Image {
        let (w, h) = n.size();
        self.cur_size = [w as f32, h as f32];
        let seed = self.seed(n);
        let i = n.index;
        match n.op {
            0x0A => self.svg(n, seed),
            0x22 => self.text(n, seed),
            0x0C => {
                let c = self.uniform_color(n, seed);
                Image::new(w, h, n.color, c)
            }
            0x02 => self.blend(n, seed),
            0x1E => self.levels(n, seed),
            0x1C => self.hsl(n, seed),
            0x04 => self.transformation(n, seed),
            0x00 => self.gradient_map(n, seed),
            0x06 if n.color => {
                use rayon::prelude::*;
                let (a, b) = (self.input_at(n.inputs[0], w, h), self.input_at(n.inputs[1], w, h));
                let sel = n.flags.to_le_bytes();
                // SAFETY: every pixel is written in `par_iter_mut` below.
                let mut o = unsafe { Image::new_uninit(w, h, true) };
                o.px.par_iter_mut().enumerate().for_each(|(k, dst)| {
                    let (pa, pb) = (a.px[k], b.px[k]);
                    let mut c = [0.0; 4];
                    for ch in 0..4 {
                        let s = sel[ch] as usize;
                        c[ch] = if s < 4 { pa[s] } else { pb[(s - 4) & 3] };
                    }
                    *dst = c;
                });
                o
            }
            0x06 => {
                use rayon::prelude::*;
                let src = self.input_at(n.inputs[0], w, h);
                let wts = self.param(n, "weights", seed).unwrap_or(vec![1.0 / 3.0, 1.0 / 3.0, 1.0 / 3.0, 0.0]);
                let flatten_alpha = n.b3 & 0x10 != 0;
                let matte_val = self.param(n, "mattelevel", seed).map_or(1.0, |m| m[0]);
                let (w0, w1, w2, w3) = (wts[0], wts[1], wts[2], wts[3]);
                // SAFETY: every pixel is written in `par_iter_mut` below.
                let mut o = unsafe { Image::new_uninit(w, h, false) };
                o.px.par_iter_mut().enumerate().for_each(|(k, dst)| {
                    let p = src.px[k];
                    let mut g = p[0] * w0 + p[1] * w1 + p[2] * w2 + p[3] * w3;
                    if flatten_alpha {
                        // alpha flattened against the matte level, default 1 (lab/py/grayprobe.py)
                        g = lerp(matte_val, g, p[3]);
                    }
                    *dst = Image::gray(g);
                });
                o
            }
            0x20 => self.bitmap(n),
            0x28 => self.pixel_processor(n, seed),
            0x08 => crate::fxmap::render(self, n, seed),
            0x24 => self.normal(n, seed),
            0x14 => self.blur(n, seed),
            0x0E => self.warp(n, seed),
            0x1A => self.sharpen(n, seed),
            0x2C => self.curve(n),
            0x2A => self.distance(n, seed),
            0x10 => self.emboss(n, seed),
            0x26 => self.dyn_gradient(n, seed),
            0x18 => self.directional_warp(n, seed),
            0x16 => self.motion_blur(n, seed),
            0x12 => self.legacy_motion_blur(n, seed),
            _ => {
                self.unsupported(i, format!("op {:#04x}", n.op));
                Image::new(w, h, n.color, if n.color { [0.0; 4] } else { Image::gray(0.0) })
            }
        }
    }

    fn blend(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let bg = self.input_at_fmt(n.inputs[0], w, h);
        let fg = self.input_at_fmt(n.inputs[1], w, h);
        let mode = n.flags & 0xF;
        let alpha_mode = (n.flags >> 11) & 3;
        let (op_img, op_const) = match n.param("opacity") {
            Slot::Input(k) => (Some(self.input_at_fmt(*k, w, h)), self.param(n, "opacitymult", seed).map_or(1.0, |v| v[0])),
            s => (None, self.slot(&s.clone(), seed).map_or(1.0, |v| v[0])),
        };
        // the Cropping area: (x0, y0) (x1, y1) as u16/32768; pixels floor(x0·w) ≤ x < floor(x1·w)
        // (same for y) blend, the others keep the background (lab/py/maskprobe.py)
        let crop = match n.param("mask") {
            Slot::Const(v) if n.flags & 0x40 != 0 && v.len() == 2 => {
                let q = |u: u32, dim: usize| ((u & 0xFFFF) as f32 / 32768.0 * dim as f32).floor() as i64;
                Some((q(v[0], w), q(v[0] >> 16, h), q(v[1], w), q(v[1] >> 16, h)))
            }
            _ => None,
        };
        // All modes and alpha modes measured against sbsrender (lab/py/blendtest.py, blendfit*.py).
        let f = |b: f32, f: f32| -> f32 {
            match mode {
                0 | 7 => f,
                1 => b + f,
                2 => b - f,
                3 => b * f,
                4 => b + 2.0 * f - 1.0,
                5 => b.max(f),
                6 => b.min(f),
                // 0/0 is 1 on the reference GPU (both versions; metalwalkwaysubstance002 705/1005,
                // all-zero inputs → 1.0: its clamp is min-first, and min(NaN, 1) = 1)
                8 => { let d = b / f; if d.is_nan() { 1.0 } else { d } }
                9 => if b < 0.5 { 2.0 * b * f } else { 1.0 - 2.0 * (1.0 - b) * (1.0 - f) },
                10 => 1.0 - (1.0 - b) * (1.0 - f),
                11 => if f < 0.5 { 2.0 * b * f + b * b * (1.0 - 2.0 * f) } else { 2.0 * b * (1.0 - f) + b.sqrt() * (2.0 * f - 1.0) },
                _ => f,
            }
        };
        // the GPU's mix: b·(1 − t) + f·t (m_brick_01 node 202: copy at opacity 0.5 of 3915 and
        // 36982 sixteen-bit codes, a tie at 20448.5 that b + (f − b)·t rounds up, the reference
        // down)
        let lerp = |a: f32, b: f32, t: f32| { a * (1.0 - t) + b * t };
        let fmt = n.format();
        let crop_q = crop.is_some();
        use rayon::prelude::*;
        let color = n.color;
        let is_half = fmt == 2;
        let op_const_clamped = op_const.clamp(0.0, 1.0);
        let op_slice = op_img.as_ref().map(|im| im.px.as_slice());
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut out_img = unsafe { Image::new_uninit(w, h, color) };
        out_img.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
            let row_base = y * w;
            let bg_row = &bg.px[row_base..row_base + w];
            let fg_row = &fg.px[row_base..row_base + w];
            let (xs, xe) = if let Some((x0, y0, x1, y1)) = crop {
                let yi = y as i64;
                if yi < y0 || yi >= y1 {
                    if is_half {
                        for (dst, &pb) in row.iter_mut().zip(bg_row) {
                            *dst = if color { pb.map(crate::image::half_trunc) } else { Image::gray(crate::image::half_trunc(pb[0])) };
                        }
                    } else {
                        row.copy_from_slice(bg_row);
                    }
                    return;
                }
                let xs = x0.clamp(0, w as i64) as usize;
                let xe = x1.clamp(0, w as i64) as usize;
                if xs > 0 {
                    if is_half {
                        for x in 0..xs {
                            let pb = bg_row[x];
                            row[x] = if color { pb.map(crate::image::half_trunc) } else { Image::gray(crate::image::half_trunc(pb[0])) };
                        }
                    } else {
                        row[..xs].copy_from_slice(&bg_row[..xs]);
                    }
                }
                if xe < w {
                    if is_half {
                        for x in xe..w {
                            let pb = bg_row[x];
                            row[x] = if color { pb.map(crate::image::half_trunc) } else { Image::gray(crate::image::half_trunc(pb[0])) };
                        }
                    } else {
                        row[xe..].copy_from_slice(&bg_row[xe..]);
                    }
                }
                (xs, xe)
            } else {
                (0, w)
            };
            let op_row = op_slice.map(|s| &s[row_base..row_base + w]);
            for x in xs..xe {
                let (pb, pf) = (bg_row[x], fg_row[x]);
                // A cropped opacity mask is rendered into a temporary mask buffer of the blend node's
                // own format before multiplying by opacitymult (sovietfloortile 3096; probe_blend_crop.py).
                // the opacity is clamped to [0, 1] (scratch/fb/blendop.py: 9, 3, 1.5 act as 1; −0.5 as 0)
                let op = if let Some(orow) = op_row {
                    let m = orow[x][0];
                    let op_m = if crop_q {
                        match fmt {
                            0 => crate::image::unorm(m, 8) as f32 / 255.0,
                            1 => crate::image::unorm(m, 16) as f32 / 65535.0,
                            2 => crate::image::half_trunc(m),
                            _ => m,
                        }
                    } else {
                        m
                    };
                    (op_const * op_m).clamp(0.0, 1.0)
                } else {
                    op_const_clamped
                };
                let mut out = if !color {
                    Image::gray(lerp(pb[0], f(pb[0], pf[0]), op))
                } else {
                    let (ba, fa) = (pb[3], pf[3]);
                    let mut c = [0.0; 4];
                    if mode == 7 {
                        // switch: every channel from background to foreground by the opacity
                        for ch in 0..4 {
                            c[ch] = lerp(pb[ch], pf[ch], op);
                        }
                    } else {
                        match alpha_mode {
                            1 => {
                                // ignore alpha
                                for ch in 0..3 {
                                    c[ch] = lerp(pb[ch], f(pb[ch], pf[ch]), op);
                                }
                                c[3] = ba + op * fa * (1.0 - ba);
                            }
                            2 => {
                                // straight: W3C compositing of the two layers, mixed by the opacity
                                let a_full = fa + ba * (1.0 - fa);
                                let a = ba * (1.0 - op) + a_full * op;
                                for ch in 0..3 {
                                    let mixed = f(pb[ch], pf[ch]) * fa * ba + pf[ch] * fa * (1.0 - ba) + pb[ch] * ba * (1.0 - fa);
                                    let pre = pb[ch] * ba * (1.0 - op) + mixed * op;
                                    c[ch] = if a != 0.0 { pre / a } else { 0.0 };
                                }
                                c[3] = a;
                            }
                            3 if mode == 0 => {
                                // premultiplied copy
                                for ch in 0..3 {
                                    c[ch] = pf[ch] * op + pb[ch] * (1.0 - fa * op);
                                }
                                c[3] = fa * op + ba * (1.0 - fa * op);
                            }
                            _ => {
                                // source alpha (premultiplied modes other than copy behave the same)
                                for ch in 0..3 {
                                    c[ch] = lerp(pb[ch], f(pb[ch], pf[ch]), fa * op);
                                }
                                c[3] = ba + op * fa * (1.0 - ba);
                            }
                        }
                    }
                    c
                };
                // Half-float blend and levels nodes truncate toward zero on storage (cream-leather-01 138;
                // probe_half.py), just like 16F FX-Maps and gradient maps.
                if is_half {
                    out = if color { out.map(crate::image::half_trunc) } else { Image::gray(crate::image::half_trunc(out[0])) };
                }
                row[x] = out;
            }
        });
        out_img
    }

    fn levels(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let src = self.input_at_fmt(n.inputs[0], w, h);
        let nc = if n.color { 4 } else { 1 };
        let get = |rt: &mut Self, name: &str, d: f32| -> Vec<f32> { rt.param(n, name, seed).unwrap_or(vec![d; nc]) };
        let (il, ih, im, ol, oh) = (get(self, "inlow", 0.0), get(self, "inhigh", 1.0), get(self, "inmid", 0.5), get(self, "outlow", 0.0), get(self, "outhigh", 1.0));
        let clamp = n.flags & 0x400 == 0;
        // every parameter is clamped to [0, 1], whatever the clamp flag (redcryptfloor 304: outhigh
        // from a function = 1.1 acts as 1; scratch/fb/lvclamp.py).
        let c01 = |v: Vec<f32>| -> Vec<f32> { v.into_iter().map(|x| x.clamp(0.0, 1.0)).collect() };
        let (il, ih, im, ol, oh) = (c01(il), c01(ih), c01(im), c01(ol), c01(oh));
        // inlow == inhigh: the range becomes 1e-4 (a ramp 1e-4 wide; exactly at inlow 0 —
        // ceiling_orna_002's levels on black areas). Only an exactly empty range: ±5e-5
        // divide as they are (scratch/fb/lvrange.py; redbrickbuilding 1106: 0.5 + 0.5/65535
        // → 5000/65535)
        let mut denom = [1.0f32; 4];
        let mut exp = [1.0f32; 4];
        let mut out_span = [1.0f32; 4];
        for c in 0..nc {
            denom[c] = if ih[c] != il[c] { ih[c] - il[c] } else { 1e-4 };
            let m = im[c];
            exp[c] = if m >= 0.5 { 1.0 + 16.0 * (m - 0.5) } else { 1.0 / (1.0 + 16.0 * (0.5 - m)) };
            out_span[c] = oh[c] - ol[c];
        }
        let is_half = n.format() == 2;
        let color = n.color;
        // SAFETY: every pixel is written in `par_iter_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, color) };
        use rayon::prelude::*;
        if !color {
            let (il0, d0, e0, ol0, os0) = (il[0], denom[0], exp[0], ol[0], out_span[0]);
            let has_gamma = e0 != 1.0;
            o.px.par_iter_mut().zip(src.px.par_iter()).for_each(|(out, p)| {
                let mut x = (p[0] - il0) / d0;
                if clamp {
                    x = x.clamp(0.0, 1.0);
                }
                if has_gamma {
                    x = x.max(0.0).powf(e0);
                }
                let mut y = ol0 + x * os0;
                if clamp {
                    y = y.clamp(0.0, 1.0);
                }
                *out = Image::gray(if is_half { crate::image::half_trunc(y) } else { y });
            });
        } else {
            o.px.par_iter_mut().zip(src.px.par_iter()).for_each(|(out, &p)| {
                let mut q = p;
                for c in 0..4 {
                    let mut x = (p[c] - il[c]) / denom[c];
                    if clamp {
                        x = x.clamp(0.0, 1.0);
                    }
                    let e = exp[c];
                    if e != 1.0 {
                        x = x.max(0.0).powf(e);
                    }
                    let mut y = ol[c] + x * out_span[c];
                    if clamp {
                        y = y.clamp(0.0, 1.0);
                    }
                    q[c] = y;
                }
                *out = if is_half { q.map(crate::image::half_trunc) } else { q };
            });
        }
        o
    }

    fn hsl(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let src = self.input_at(n.inputs[0], w, h);
        let hue = self.param(n, "hue", seed).map_or(0.5, |v| v[0]);
        let sat = self.param(n, "saturation", seed).map_or(0.5, |v| v[0]);
        let lum = self.param(n, "luminosity", seed).map_or(0.5, |v| v[0]);
        // SAFETY: every pixel is written in `par_iter_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, true) };
        use rayon::prelude::*;
        let dh = (hue - 0.5) * 2.0;
        let ds = 2.0 * (sat - 0.5);
        let dl = 2.0 * (lum - 0.5);
        o.px.par_iter_mut().enumerate().for_each(|(k, out)| {
            let p = src.px[k];
            let (mut hh, mut s, mut l) = rgb_to_hsl(p[0], p[1], p[2]);
            hh = (hh + dh).rem_euclid(1.0);
            s = (s + ds).clamp(0.0, 1.0);
            l = (l + dl).clamp(0.0, 1.0);
            let (r, g, b) = hsl_to_rgb(hh, s, l);
            *out = [r, g, b, p[3]];
        });
        o
    }

    fn mip_levels_fmt(&mut self, k: usize, fmt: u32) -> std::sync::Arc<Vec<Image>> {
        if let Some(c) = self.mip_cache.get(&(k, fmt)) {
            return c.clone();
        }
        let mut chain = crate::image::transform_mips(self.img(k), fmt, self.p.nodes[k].format());
        chain.remove(0);
        let rc = std::sync::Arc::new(chain);
        self.mip_cache.insert((k, fmt), rc.clone());
        rc
    }

    /// SVG (op 0x0a): a command stream of words (low 3 bits command, the rest n): 3 set color
    /// (RGB24; gray = the channel mean), 1 fill: n points (u16 x, y / 65536) as a **triangle strip**,
    /// 2 stroke n points, 4/5 gradients (unused in the corpus), 0 end. No anti-aliasing: a pixel is
    /// covered when its centre is inside a triangle (scratch/fb/svgprobe.py: rectangle, triangle,
    /// concave strip and a 0.6-px bar exact). Background: the color param (byte3 bit 1), else
    /// transparent black. Strokes: 1-px lines by the diamond-exit rule. TODO: background input
    /// (byte3 bit 2, unused in the corpus), edge tie rules, gradients (unused).
    fn svg(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let p = self.p;
        let bgc = self.param(n, "color", seed);
        let bg = match (&bgc, n.color) {
            (Some(v), true) => [v[0], v[1], v[2], v.get(3).copied().unwrap_or(1.0)],
            (Some(v), false) => Image::gray(v[0]),
            (None, true) => [0.0; 4],
            (None, false) => Image::gray(0.0),
        };
        let mut img = match n.inputs.first() { Some(&k) => self.input_at(k, w, h).as_ref().clone(), None => Image::new(w, h, n.color, bg) };
        let mut o = n.data;
        let mut color = [1.0f32, 1.0, 1.0, 1.0];
        // vertices snap to 1/256 px (8 sub-pixel bits) and a centre exactly on an edge counts for
        // top-left edges (variant 1): corpus SVG nodes 12 of 42 failing ones exact, total error ÷4
        let svg_tie: u32 = 1;
        let svg_snap: f64 = 256.0;
        for _ in 0..1_000_000 {
            let wd = p.w(o); o += 4;
            let (cmd, cnt) = (wd & 7, (wd >> 3) as usize);
            match cmd {
                0 => break,
                // the low byte is red (geometric_flowers_v2 5496…7968: yellow/red where the
                // high-byte-red order gave cyan/blue)
                3 => color = [(cnt & 255) as f32 / 255.0, ((cnt >> 8) & 255) as f32 / 255.0, ((cnt >> 16) & 255) as f32 / 255.0, 1.0],
                1 | 2 => {
                    // a strip lies inside the program (malformed counts would allocate gigabytes)
                    let cnt = cnt.min(p.b.len() / 4);
                    let snap = svg_snap;
                    let off: (f64, f64) = (0.0, 0.0);
                    let pts: Vec<(f64, f64)> = (0..cnt).map(|i| {
                        let v = p.w(o + 4 * i);
                        let (x, y) = ((v & 0xFFFF) as f64 / 65536.0 + off.0 / w as f64, (v >> 16) as f64 / 65536.0 + off.1 / h as f64);
                        // GPU vertex snapping to 1/snap pixel
                        ((x * w as f64 * snap).round() / (snap * w as f64), (y * h as f64 * snap).round() / (snap * h as f64))
                    }).collect();
                    o += 4 * cnt;
                    let c = if n.color { color } else { Image::gray((color[0] + color[1] + color[2]) / 3.0) };
                    if cmd == 2 {
                        // stroke: a 1-px aliased line strip, OpenGL's diamond-exit rule: a pixel is lit
                        // when the segment crosses its diamond |dx| + |dy| < ½ and does not end inside
                        // it (svgprobe.py strokes: horizontal, vertical, diagonal, polyline exact)
                        let pp: Vec<(f64, f64)> = pts.iter().map(|&(x, y)| (x * w as f64, y * h as f64)).collect();
                        for sg in pp.windows(2) {
                            let (a, b) = (sg[0], sg[1]);
                            let (dx, dy) = (b.0 - a.0, b.1 - a.1);
                            let min_l1 = |cx: f64, cy: f64| -> f64 {
                                let mut ts = [0.0, 1.0, 0.0, 0.0];
                                let mut len = 2usize;
                                if dx != 0.0 { ts[len] = (cx - a.0) / dx; len += 1; }
                                if dy != 0.0 { ts[len] = (cy - a.1) / dy; len += 1; }
                                let mut best = f64::INFINITY;
                                for &t in &ts[..len] {
                                    if (0.0..=1.0).contains(&t) {
                                        let d = ((a.0 + t * dx) - cx).abs() + ((a.1 + t * dy) - cy).abs();
                                        if d < best { best = d; }
                                    }
                                }
                                best
                            };
                            let (x0, x1) = ((a.0.min(b.0) - 1.0).floor().max(0.0) as usize, ((a.0.max(b.0) + 1.0).ceil() as usize).min(w - 1));
                            let (y0, y1) = ((a.1.min(b.1) - 1.0).floor().max(0.0) as usize, ((a.1.max(b.1) + 1.0).ceil() as usize).min(h - 1));
                            for py in y0..=y1 {
                                for px in x0..=x1 {
                                    let (cx, cy) = (px as f64 + 0.5, py as f64 + 0.5);
                                    if min_l1(cx, cy) < 0.5 && !((b.0 - cx).abs() + (b.1 - cy).abs() < 0.5) {
                                        img.px[py * w + px] = c;
                                    }
                                }
                            }
                        }
                        continue;
                    }
                    for t in pts.windows(3) {
                        let (a, b, cc) = (t[0], t[1], t[2]);
                        // zero-area triangles (repeated points join the strip's pieces) cover nothing
                        if (b.0 - a.0) * (cc.1 - a.1) - (b.1 - a.1) * (cc.0 - a.0) == 0.0 { continue; }
                        let (x0, x1) = (a.0.min(b.0).min(cc.0), a.0.max(b.0).max(cc.0));
                        let (y0, y1) = (a.1.min(b.1).min(cc.1), a.1.max(b.1).max(cc.1));
                        let px0 = ((x0 * w as f64 - 0.5).floor().max(0.0)) as usize;
                        let px1 = ((x1 * w as f64 - 0.5).ceil().min(w as f64 - 1.0)).max(0.0) as usize;
                        let py0 = ((y0 * h as f64 - 0.5).floor().max(0.0)) as usize;
                        let py1 = ((y1 * h as f64 - 0.5).ceil().min(h as f64 - 1.0)).max(0.0) as usize;
                        let e = |p: (f64, f64), q: (f64, f64), x: f64, y: f64| (q.0 - p.0) * (y - p.1) - (q.1 - p.1) * (x - p.0);
                        // orient so that the interior gives positive edge functions; centres exactly on
                        // an edge count for "top-left" edges only
                        let (a, b, cc) = if e(a, b, cc.0, cc.1) < 0.0 { (a, cc, b) } else { (a, b, cc) };
                        let tie = svg_tie;
                        let owns = |p: (f64, f64), q: (f64, f64)| -> bool {
                            let (dx, dy) = (q.0 - p.0, q.1 - p.1);
                            match tie { 0 => true, 1 => dy < 0.0 || (dy == 0.0 && dx > 0.0), 2 => dy > 0.0 || (dy == 0.0 && dx < 0.0),
                                3 => dy < 0.0 || (dy == 0.0 && dx < 0.0), _ => dy > 0.0 || (dy == 0.0 && dx > 0.0) }
                        };
                        let (o1, o2, o3) = (owns(a, b), owns(b, cc), owns(cc, a));
                        let (e1x, e1y) = (b.0 - a.0, b.1 - a.1);
                        let (e2x, e2y) = (cc.0 - b.0, cc.1 - b.1);
                        let (e3x, e3y) = (a.0 - cc.0, a.1 - cc.1);
                        let wf = w as f64;
                        let hf = h as f64;
                        let rows = py1 - py0 + 1;
                        let cols = px1 - px0 + 1;
                        if rows * cols >= 4096 && rows >= 8 {
                            use rayon::prelude::*;
                            img.px[py0 * w..(py1 + 1) * w]
                                .par_chunks_mut(w)
                                .enumerate()
                                .for_each(|(dy, row_slice)| {
                                    let py = py0 + dy;
                                    let y = (py as f64 + 0.5) / hf;
                                    let r1 = e1x * (y - a.1);
                                    let r2 = e2x * (y - b.1);
                                    let r3 = e3x * (y - cc.1);
                                    for px in px0..=px1 {
                                        let x = (px as f64 + 0.5) / wf;
                                        let d1 = r1 - e1y * (x - a.0);
                                        if d1 < 0.0 || (d1 == 0.0 && !o1) { continue; }
                                        let d2 = r2 - e2y * (x - b.0);
                                        if d2 < 0.0 || (d2 == 0.0 && !o2) { continue; }
                                        let d3 = r3 - e3y * (x - cc.0);
                                        if d3 > 0.0 || (d3 == 0.0 && o3) { row_slice[px] = c; }
                                    }
                                });
                        } else {
                            for py in py0..=py1 {
                                let y = (py as f64 + 0.5) / hf;
                                let r1 = e1x * (y - a.1);
                                let r2 = e2x * (y - b.1);
                                let r3 = e3x * (y - cc.1);
                                let row = py * w;
                                for px in px0..=px1 {
                                    let x = (px as f64 + 0.5) / wf;
                                    let d1 = r1 - e1y * (x - a.0);
                                    if d1 < 0.0 || (d1 == 0.0 && !o1) { continue; }
                                    let d2 = r2 - e2y * (x - b.0);
                                    if d2 < 0.0 || (d2 == 0.0 && !o2) { continue; }
                                    let d3 = r3 - e3y * (x - cc.0);
                                    if d3 > 0.0 || (d3 == 0.0 && o3) { img.px[row + px] = c; }
                                }
                            }
                        }
                    }
                }
                4 => o += 8 * cnt,
                5 => o += 4 * cnt,
                _ => { self.unsupported(n.index, "SVG command"); break; }
            }
        }
        img
    }

    /// Text (op 0x22): the string (block offset data: u32 n, n UTF-32 code points) in the embedded
    /// font (data2: u32 id, u32 length, the TrueType file), anti-aliased. Layout model under test:
    /// baseline anchor at (½, ½) + position, em = fontsize·K
    /// 0 left / 1 centre / 2 right of the advance width. TODO: matrix, fit K, the AA rule, CFF fonts.
    fn text(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let p = self.p;
        let bg = if n.color { [0.0; 4] } else { Image::gray(0.0) };
        let mut img = match n.inputs.first() { Some(&k) => self.input_at(k, w, h).as_ref().clone(), None => Image::new(w, h, n.color, bg) };
        // flags bits 0-1: 0 the string in the block (u32 count, UTF-32), 2 a string input's uid
        let cps: Vec<u32> = if n.flags & 3 == 2 {
            match self.strings.get(&(n.data as u32)) {
                Some(s) => s.chars().map(|c| c as u32).collect(),
                None => { self.unsupported(n.index, "text from an unknown string input"); return img; }
            }
        } else {
            let cnt = p.w(n.data) as usize;
            (0..cnt.min(4096)).map(|i| p.w(n.data + 4 + 4 * i)).collect()
        };
        if n.data2 == 0 { self.unsupported(n.index, "text without a font"); return img; }
        let flen = p.w(n.data2 + 4) as usize;
        let fdata = p.bytes(n.data2 + 8, flen);
        let Some(font) = crate::text::Font::parse(fdata) else { self.unsupported(n.index, "text font (not TrueType)"); return img };
        let color = self.param(n, "color", seed).unwrap_or(vec![1.0; 4]);
        let pos = self.param(n, "position", seed).unwrap_or(vec![0.0, 0.0]);
        // the matrix maps an output offset from the anchor (0.5 + position) to text space,
        // column-major as the transformation node's: t = (m0 dx + m2 dy, m1 dx + m3 dy)
        // (textprobe: [2,0,0,1] halves the width, [0,1,−1,0] turns the text 90° anticlockwise);
        // outlines go the other way, d = M⁻¹ t
        let mat = self.param(n, "matrix", seed).unwrap_or(vec![1.0, 0.0, 0.0, 1.0]);
        let (m0, m1, m2, m3) = (mat[0] as f64, mat[1] as f64, mat[2] as f64, mat[3] as f64);
        let det = m0 * m3 - m2 * m1;
        let inv = if det.abs() > 1e-12 { [m3 / det, -m1 / det, -m2 / det, m0 / det] } else { [1.0, 0.0, 0.0, 1.0] };
        let _ident = mat[..4] == [1.0, 0.0, 0.0, 1.0];
        let piv = (0.5 + pos[0] as f64, 0.5 + pos[1] as f64);
        let to_out = move |x: f64, y: f64| -> (f64, f64) {
            let (dx, dy) = (x - piv.0, y - piv.1);
            (piv.0 + inv[0] * dx + inv[2] * dy, piv.1 + inv[1] * dx + inv[3] * dy)
        };
        let fsize = self.param(n, "fontsize", seed).map_or(0.25, |v| v[0]);   // default measured (textprobe)
        // alignment 0 left, 1 centre, 2 right; 3: from the "alignment" function
        let align = match (n.flags >> 12) & 3 {
            3 => self.param(n, "alignment", seed).map_or(0, |v| (v[0].round() as i64).clamp(0, 2) as u32),
            a => a,
        };
        // the font size is the line height ascent − descent (hhea), not the em (checker_1m 427)
        let k: f64 = font.upem / (font.ascent - font.descent);
        let em = fsize as f64 * k;                     // uv per em
        let sc = em / font.upem;
        // lines at '\n', each aligned on its own; the baseline steps down by the font's line height
        // ascent − descent + lineGap of hhea (scratch/fb/textprobe.py: 52.70 px at fontsize 0.2 in
        // 256², Liberation Sans 1854/−434/67; hhea lineGap 1000 → 73.2; OS/2 metrics ignored)
        let lh = (font.ascent - font.descent + font.line_gap) / (font.ascent - font.descent) * fsize as f64;
        // segments per quadratic
        // all lines go through one rasterization, then one box clips them (textprobe made fonts):
        // rows floor(first line's ascender line) to floor(last line's descender line), columns
        // floor(left) to ceil(right) of the widest line's ink box — a narrower line reaching past it
        // is cut ('P\nB' right-aligned: P stops at ceil of B's right edge), a descender crossing into
        // the next line is not ('D\nP').
        // one polygon set per glyph: each glyph is rasterized on its own and laid "over" the others
        let mut glyph_polys: Vec<Vec<Vec<(f64, f64)>>> = vec![];
        // flattened in font units (stb_truetype: flatness 0.35 px over min(scale_x, scale_y)),
        // where the pixel-space row norms of the inverse matrix give the effective x/y scales
        // (foliage 1174/1963 matrix [2.103,0,0,3.998], swater-gen 164 [0.99,0,0,0.78], tp_mat2
        // shears/rotations/magnifications all exact).
        let mat_px = (w as f64 * inv[0].hypot(inv[2])).min(h as f64 * inv[1].hypot(inv[3])).max(1e-12);
        let px_per_unit = sc * mat_px;
        let flat = 0.35 / px_per_unit;
        let mut flat_cache: HashMap<usize, Vec<Vec<(f64, f64)>>> = HashMap::new();
        let nlines = cps.split(|&c| c == 10).count();
        let (mut lo_all, mut hi_all) = (f64::INFINITY, f64::NEG_INFINITY);
        let (mut wide, mut wide_adv_box) = (f64::NEG_INFINITY, (0.0f64, 0.0f64));
        let (mut top, mut bot) = (0.0f64, 0.0f64);
        for (li, line) in cps.split(|&c| c == 10).enumerate() {
            let gids: Vec<usize> = line.iter().filter(|&&c| c != 13).map(|&c| font.glyph_index(c)).collect();
            // pair kerning ('kern' table) moves each glyph after the first
            let kmode: u32 = 1;
            let kern = |a: usize, b: usize| -> f64 {
                let kx = font.kern(a, b) * sc * w as f64;   // output pixels
                (match kmode { 0 => 0.0, 1 => kx, 3 => (kx * 64.0).round() / 64.0, _ => kx.round() }) / (sc * w as f64)
            };
            let kerns: Vec<f64> = (0..gids.len()).map(|i| if i == 0 { 0.0 } else { kern(gids[i - 1], gids[i]) }).collect();
            // centre and right alignment move the line by half or all of its ink width, the union
            // of the glyphs' bounding boxes (an empty glyph, a space, a zero-width box at its pen)
            // from the first xMin to the last pen + xMax, with the pen origin (not the ink) at
            // anchor − width (textprobe made glyphs: 'I' with ink 100..400 centred moves by −150
            // units, 'IJ' right-aligned by −1800, 'sB' right-aligned ends at the anchor like 'B').
            let (lo, hi, has_bounds) = {
                let (mut pen, mut lo, mut hi) = (0.0, f64::INFINITY, f64::NEG_INFINITY);
                for (gi, &g) in gids.iter().enumerate() {
                    pen += kerns[gi];
                    let (a, b) = font.xbounds(g).unwrap_or((0.0, 0.0));
                    lo = lo.min(pen + a); hi = hi.max(pen + b);
                    pen += font.advance(g);
                }
                if hi >= lo { (lo, hi, true) } else { (0.0, 0.0, false) }
            };
            if has_bounds { lo_all = lo_all.min(lo); hi_all = hi_all.max(hi); }
            let total = (hi - lo) * sc;
            let ax = 0.5 + pos[0] as f64 - match align { 1 => total / 2.0, 2 => total, _ => 0.0 };
            let ay = 0.5 + pos[1] as f64 + li as f64 * lh;
            if total > wide { wide = total; wide_adv_box = (ax + lo * sc, ax + hi * sc); }
            if li == 0 { top = ay - font.ascent * sc; }
            if li + 1 == nlines { bot = ay - font.descent * sc; }
            let mut pen = 0.0;
            for (gi, &g) in gids.iter().enumerate() {
                pen += kerns[gi];
                let gx = ax + pen * sc;
                let place = |x: f64, y: f64| -> (f64, f64) {
                    let (u, v) = to_out(gx + x * sc, ay - y * sc);
                    (u * w as f64, v * h as f64)
                };
                let flattened = flat_cache.entry(g).or_insert_with(|| {
                    // CFF fonts: Type 2 charstrings, stb's cubic flattening
                    font.flatten_cff(g, flat).unwrap_or_else(|| {
                        let outline = font.outline(g, 0);
                        crate::text::flatten_stb(&outline, flat)
                    })
                });
                let mut polys = Vec::with_capacity(flattened.len());
                for pl in flattened.iter() {
                    polys.push(pl.iter().map(|&(x, y)| place(x, y)).collect());
                }
                glyph_polys.push(polys);
                pen += font.advance(g);
            }
        }
        // tiling (byte 3 bit 0 x, bit 1 y) wraps glyphs across the edges, the box with them
        // (textprobe: 'Wide line' off the left edge reappears at the right with bit 0 only)
        let (tx, ty) = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        // glyphs combine "over" (a + b − ab), each glyph's coverage a byte (textprobe: a half-pixel
        // rectangle stacked 1–4 times gives 127, 191, 223, 239 /255 = 1 − (1 − 127/255)ⁿ; 'll' at
        // small sizes).
        let clip_box = true.then(|| {
            // whole-text horizontal clip box uses the union (lo_all, hi_all) of all non-empty
            // lines' unaligned ink bounds, aligned as one block (tp_clip probes 0–4: left-aligned
            // "0123\n...\np" in foliage 1174 keeps 'p''s left serif, right-aligned "Hq\nWide line"
            // clips at anchor + min_lo); with a matrix its four corners are mapped to the output
            let wide_box = if lo_all > hi_all {
                wide_adv_box
            } else {
                let w_all = (hi_all - lo_all) * sc;
                let box_ax = 0.5 + pos[0] as f64 - match align { 1 => w_all / 2.0, 2 => w_all, _ => 0.0 };
                (box_ax + lo_all * sc, box_ax + hi_all * sc)
            };
            let corners = [to_out(wide_box.0, top), to_out(wide_box.1, top), to_out(wide_box.0, bot), to_out(wide_box.1, bot)];
            let (bx0, bx1, by0, by1) = corners.iter().fold((f64::INFINITY, f64::NEG_INFINITY, f64::INFINITY, f64::NEG_INFINITY),
                |a, p| (a.0.min(p.0), a.1.max(p.0), a.2.min(p.1), a.3.max(p.1)));
            let (r0, r1) = ((by0 * h as f64).floor() as i64, (by1 * h as f64).floor() as i64);
            let (c0, c1) = ((bx0 * w as f64).floor() as i64, (bx1 * w as f64).ceil() as i64 - 1);
            (c0, c1, r0, r1, by0, by1)
        });
        let mut jobs: Vec<(usize, usize, usize, usize, Vec<Vec<(f64, f64)>>)> = Vec::with_capacity(glyph_polys.len());
        for gp in glyph_polys {
            if gp.is_empty() { continue; }
            let mut copies: Vec<((i64, i64), Vec<Vec<(f64, f64)>>)> = Vec::new();
            if tx || ty {
                let (x0, x1, y0, y1) = gp.iter().flatten().fold((f64::INFINITY, f64::NEG_INFINITY, f64::INFINITY, f64::NEG_INFINITY),
                    |a, p| (a.0.min(p.0), a.1.max(p.0), a.2.min(p.1), a.3.max(p.1)));
                copies.push(((0, 0), gp.clone()));
                for dy in [-1i32, 0, 1] {
                    for dx in [-1i32, 0, 1] {
                        if (dx == 0 && dy == 0) || (dx != 0 && !tx) || (dy != 0 && !ty) { continue; }
                        let (oxi, oyi) = (dx as i64 * w as i64, dy as i64 * h as i64);
                        let (ox, oy) = (oxi as f64, oyi as f64);
                        if x1 + ox <= 0.0 || x0 + ox >= w as f64 || y1 + oy <= 0.0 || y0 + oy >= h as f64 { continue; }
                        copies.push(((oxi, oyi), gp.iter().map(|pl| pl.iter().map(|p| (p.0 + ox, p.1 + oy)).collect()).collect()));
                    }
                }
            } else {
                copies.push(((0, 0), gp));
            }
            for ((oxi, oyi), c) in copies {
                let (x0, x1, y0, y1) = c.iter().flatten().fold((f64::INFINITY, f64::NEG_INFINITY, f64::INFINITY, f64::NEG_INFINITY),
                    |a, p| (a.0.min(p.0), a.1.max(p.0), a.2.min(p.1), a.3.max(p.1)));
                if !(x0 < x1 && y0 < y1) { continue; }
                let (cx0, cx1, cy0, cy1) = match clip_box {
                    Some((c0, c1, r0, r1, _, _)) => ((c0 + oxi).max(0), (c1 + 1 + oxi).min(w as i64), (r0 + oyi).max(0), (r1 + 1 + oyi).min(h as i64)),
                    None => (0, w as i64, 0, h as i64),
                };
                let (bx0, by0) = ((x0.floor() as i64).max(cx0), (y0.floor() as i64).max(cy0));
                let (bx1, by1) = ((x1.ceil() as i64 + 1).min(cx1), (y1.ceil() as i64 + 1).min(cy1));
                if bx1 <= bx0 || by1 <= by0 { continue; }
                let (bw, bh) = ((bx1 - bx0) as usize, (by1 - by0) as usize);
                let local: Vec<Vec<(f64, f64)>> = c.iter().map(|pl| pl.iter().map(|p| (p.0 - bx0 as f64, p.1 - by0 as f64)).collect()).collect();
                jobs.push((bx0 as usize, by0 as usize, bw, bh, local));
            }
        }
        let mut cov = vec![0f32; w * h];
        let rastered: Vec<(usize, usize, usize, usize, Vec<f32>)> = if jobs.len() >= 4 {
            use rayon::prelude::*;
            jobs.into_par_iter()
                .map(|(bx0, by0, bw, bh, local)| {
                    let gc = crate::text::rasterize(&local, bw, bh);
                    (bx0, by0, bw, bh, gc)
                })
                .collect()
        } else {
            jobs.into_iter()
                .map(|(bx0, by0, bw, bh, local)| {
                    let gc = crate::text::rasterize(&local, bw, bh);
                    (bx0, by0, bw, bh, gc)
                })
                .collect()
        };
        for (bx0, by0, bw, bh, gc) in rastered {
            for yy in 0..bh {
                let row = (by0 + yy) * w + bx0;
                let g_row = yy * bw;
                for xx in 0..bw {
                    let a = gc[g_row + xx];
                    if a <= 0.0 { continue; }
                    let a = ((a * 255.0 + 0.5).floor().min(255.0)) / 255.0;   // stb: (int)(|k|·255 + ½)
                    let o = &mut cov[row + xx];
                    *o = *o + a * (1.0 - *o);
                }
            }
        }
        let col4: [f32; 4] = std::array::from_fn(|c| color[c.min(color.len() - 1)]);
        let is_color = n.color;
        if img.px.len() >= 16_384 {
            use rayon::prelude::*;
            img.px.par_chunks_mut(16_384).zip(cov.par_chunks(16_384)).for_each(|(dst_chunk, cov_chunk)| {
                for (dst, &a) in dst_chunk.iter_mut().zip(cov_chunk) {
                    if a <= 0.0 { continue; }
                    let d = *dst;
                    *dst = if is_color {
                        [
                            d[0] + (col4[0] - d[0]) * a,
                            d[1] + (col4[1] - d[1]) * a,
                            d[2] + (col4[2] - d[2]) * a,
                            d[3] + (col4[3] - d[3]) * a,
                        ]
                    } else {
                        Image::gray(d[0] + (col4[0] - d[0]) * a)
                    };
                }
            });
        } else {
            for (dst, &a) in img.px.iter_mut().zip(&cov) {
                if a <= 0.0 { continue; }
                let d = *dst;
                *dst = if is_color {
                    [
                        d[0] + (col4[0] - d[0]) * a,
                        d[1] + (col4[1] - d[1]) * a,
                        d[2] + (col4[2] - d[2]) * a,
                        d[3] + (col4[3] - d[3]) * a,
                    ]
                } else {
                    Image::gray(d[0] + (col4[0] - d[0]) * a)
                };
            }
        }
        img
    }

    fn transformation(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let k = n.inputs[0];
        let m = self.param(n, "matrix", seed).unwrap_or(vec![1.0, 0.0, 0.0, 1.0]);
        let off = self.param(n, "offset", seed).unwrap_or(vec![0.0, 0.0]);
        let matte = self.param(n, "mattecolor", seed).unwrap_or(vec![0.0, 0.0, 0.0, 0.0]);
        let tiling = n.b3 & 3;
        let wrap = (tiling & 1 != 0, tiling & 2 != 0);
        let bilinear = n.flags & 0x20 != 0;
        let mip = n.flags & 0x1F;
        // mip: 0x1f automatic, 0x1e from a function, else a manual level.
        // Measured (lab/py/xfprobe.py): the matrix maps output to source directly, column-major,
        // and the offset adds in source space: uv_src = (m0 dx + m2 dy, m1 dx + m3 dy) + 0.5 + offset.
        let manual = match mip {
            0x1F => None,
            0x1E => Some(self.param(n, "miplevel", seed).map_or(0.0, |v| v[0])),
            m => Some(m as f32),
        };
        let (sw, sh) = (self.img(k).w, self.img(k).h);
        // Auto-mip (mip = 0x1F) with a signed-permutation matrix ([±1,0,0,±1] or [0,±1,±1,0]) and
        // zero offset resizes per axis via mip halvings / 2× bilinear upsamples and flips/rotates
        // texels (wallpaper 406 m=[-1,0,0,-1], xf_all_probe/xf_ns). Manual mip levels (including
        // manual 0, flags=0x20: green-mosaic 98, pine_wood_panel_v2 284) sample the chosen level
        // directly without the auto-mip / 2×-upsample chain.
        let identity = m[..4] == [1.0, 0.0, 0.0, 1.0] && off[..2] == [0.0, 0.0];
        let dihedral = off[..2] == [0.0, 0.0]
            && ((m[0].abs() == 1.0 && m[1] == 0.0 && m[2] == 0.0 && m[3].abs() == 1.0)
                || (m[0] == 0.0 && m[1].abs() == 1.0 && m[2].abs() == 1.0 && m[3] == 0.0));
        if dihedral && bilinear && manual.is_none() {
            let (tw, th) = if m[0] == 0.0 { (h, w) } else { (w, h) };
            let mut cur = self.img(k).clone();
            // per axis: a larger source is halved along that axis (pair averages, as its mip
            // levels are stored), a smaller one doubled — feather_generator node 1, a 16×256 FX-Map
            // in a 128² node: x interpolated at the source's 16 px, y averaged (sampling the 8×128
            // mip level moved a one-code step by a pixel).
            {
                // the source's format (redbrickbuilding 1008, 16-bit 32² → 128²: one code off with
                // float weights)
                let f = self.p.nodes[k].format();
                // the halved levels are stored in the transformation's own format (stone_flat_wall 3,
                // 4096² bitmap → 128² 8-bit: 0.0078 → 0.0039, banana_skin_02 265 exact; lizard_scales 3
                // stays exact).
                let mf = n.format();
                let mut sample_fmt = self.p.nodes[k].format();
                while cur.w > tw || cur.h > th {
                    cur = cur.downsample_axes_sampled(cur.w > tw, cur.h > th, mf, sample_fmt);
                    sample_fmt = mf;
                }
                while cur.w < tw || cur.h < th {
                    cur = cur.upsample_axes_fmt(cur.w < tw, cur.h < th, wrap, f);
                }
                if identity {
                    cur.color = n.color;
                    return cur;
                }
                use rayon::prelude::*;
                // SAFETY: every pixel is written in `par_chunks_mut` below.
                let mut out = unsafe { Image::new_uninit(w, h, n.color) };
                let (m0, m1, m2, m3) = (m[0], m[1], m[2], m[3]);
                out.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
                    if m0 != 0.0 {
                        let sy = if m3 > 0.0 { y } else { h - 1 - y };
                        if m0 > 0.0 {
                            row.copy_from_slice(&cur.px[sy * cur.w..sy * cur.w + w]);
                        } else {
                            for (x, dst) in row.iter_mut().enumerate() {
                                *dst = cur.at(w - 1 - x, sy);
                            }
                        }
                    } else {
                        let sx = if m2 > 0.0 { y } else { h - 1 - y };
                        for (x, dst) in row.iter_mut().enumerate() {
                            let sy = if m1 > 0.0 { x } else { w - 1 - x };
                            *dst = cur.at(sx, sy);
                        }
                    }
                });
                return out;
            }
        }
        // row norms |grad tx|, |grad ty| in output pixel steps (adras_atlas4 135, xf_all_probe/xf_ns:
        // 11.3, 14.1 vk and 14.1 sse2 all select level 2 on [2.20,0.69,-2.10,0.72] and level 1 on M^T)
        let du = ((m[0] * sw as f32 / w as f32).powi(2) + (m[2] * sw as f32 / h as f32).powi(2)).sqrt();
        let dv = ((m[1] * sh as f32 / w as f32).powi(2) + (m[3] * sh as f32 / h as f32).powi(2)).sqrt();
        let lod_raw = du.max(dv).log2();
        // measured: the nearest mip level, no blending between levels (lab/py/lodtest.py, xf_all_probe,
        // probe_hi: 14.1 vk and sse2 switch 0→1 and 1→2 in [k+0.49950, k+0.49960], so bias +1/2048 puts
        // threshold at k+0.4995117: led_stripe 908 lod 0.4999862 and worn_rope 298 lod 0.49999985 take
        // level 1 while geometric_flowers_v2 6383 lod 1.4990531 stays level 1)
        let mip_bias = 1.0 / 2048.0;
        let level = match manual {
            Some(l) => l.max(0.0).round() as usize,
            None => (lod_raw.max(0.0) + 0.5 + mip_bias).floor() as usize,
        };
        // transformation builds mip levels >= 1 in its own format (white-sand 1521/1526, xfmipfmt2/3:
        // UNORM8 -> 32F xf gives float mips, 32F -> UNORM8 xf gives 8-bit mips; embedded bitmaps
        // keep float mips on non-identity, lizard_scales 3).
        let xf_mip_fmt = if self.p.nodes[k].op & 0xFE == 0x20 { 3 } else { n.format() };
        // nearest filtering samples the chosen mip level too (scratch/pp2/xf.py)
        let levels = if level > 0 { Some(self.mip_levels_fmt(k, xf_mip_fmt)) } else { None };
        let src = self.img(k);
        let img: &Image = match &levels {
            // a 1 px source has no levels: it is its own smallest level
            Some(l) if !l.is_empty() => &l[(level - 1).min(l.len() - 1)],
            _ => src,
        };
        use rayon::prelude::*;
        let color = n.color;
        // the format the sampled texels are stored in (an embedded bitmap's mip levels are float)
        let src_fmt = if level > 0 { xf_mip_fmt } else { self.p.nodes[k].format() };
        let border_mode: u32 = 0;
        let matte_px = if color { [matte[0], matte[1], matte[2], matte[3]] } else { Image::gray(matte[0]) };
        // an identity matrix with a manual level clamps to the edge texel
        // (xfborder.py "identity manual1"; miptest.py levels 2, 3, 5)
        let border = match border_mode {
            _ if identity => None,
            1 => Some([0.0; 4]),
            _ => Some(matte_px),
        };
        let (m0, m1, m2, m3) = (m[0], m[1], m[2], m[3]);
        let (off0, off1) = (off[0], off[1]);
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut out = unsafe { Image::new_uninit(w, h, color) };
        out.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
            let dy = (y as f32 + 0.5) / h as f32 - 0.5;
            for (x, dst) in row.iter_mut().enumerate() {
                let dx = (x as f32 + 0.5) / w as f32 - 0.5;
                let u = m0 * dx + m2 * dy + 0.5 + off0;
                let v = m1 * dx + m3 * dy + 0.5 + off1;
                // bilinear samples past a non-tiled edge keep blending with the border
                // (xfmag.py o1: u = 1.011 still weighs the last texel 0.32)
                // tiled axes too: the coupled 1/256 cross weight (xfcross.py, random source)
                *dst = if bilinear && border_mode != 2 {
                    // 14.1 blends the edge-clamped texture with the matte using float
                    // coverage, separately from the texture unit's 1/256 weights.
                    // Measured by strict_xf/probe/edges.sbsar (all tilings, mip 0/2,
                    // UNORM/float, nonzero matte). The interior sampler is unchanged.
                    if let Some(matte) = border {
                        let (tx, ty) = (u * img.w as f32 - 0.5, v * img.h as f32 - 0.5);
                        let cx = if wrap.0 { 1.0 } else { (tx + 1.0).min(img.w as f32 - tx).clamp(0.0, 1.0) };
                        let cy = if wrap.1 { 1.0 } else { (ty + 1.0).min(img.h as f32 - ty).clamp(0.0, 1.0) };
                        let coverage = cx * cy;
                        if coverage == 0.0 {
                            matte
                        } else if coverage < 1.0 {
                            let p = img.bilinear_or(u, v, wrap, None, src_fmt);
                            std::array::from_fn(|c| p[c] * coverage + matte[c] * (1.0 - coverage))
                        } else {
                            img.bilinear_or(u, v, wrap, border, src_fmt)
                        }
                    } else {
                        img.bilinear_or(u, v, wrap, border, src_fmt)
                    }
                } else {
                    let outside = (!wrap.0 && !(0.0..=1.0).contains(&u)) || (!wrap.1 && !(0.0..=1.0).contains(&v));
                    if outside {
                        matte_px
                    } else if bilinear {
                        img.bilinear(u, v, wrap)
                    } else {
                        img.nearest(u, v, wrap)
                    }
                };
            }
        });
        out
    }

    /// Normal from a height map. Measured with an impulse (lab/py/normalimpulse.py): backward
    /// differences, n ∝ (−k (h(x) − h(x−1)), −k (h(y) − h(y−1)), 1), k = intensity × size / 256;
    /// edges clamp when not tiled and wrap when tiled. Alpha is the height.
    /// TODO: pixelsize, input2alpha off.
    fn normal(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        // a larger input is read at its own size: differences one input texel apart, bilinear at
        // the node's pixel centres, scaled by the input's size (lab/py/normalbig.py: 64² normal of a
        // 128² height, exact; as the warp's gradient).
        let src = self.images[n.inputs[0]].clone().expect("input computed");
        let sfmt = self.tex_format(n.inputs[0]);
        let intensity = self.param(n, "intensity", seed).map_or(1.0, |v| v[0]);
        // inversedy: a bool slot — 1 true (no word), 2 a function such as `normal_format == 1`
        // (orange-hairs node 156)
        let inv = match n.param("inversedy") {
            Slot::Const(w) => w.first().is_some_and(|&x| x != 0),
            Slot::Fn(_) => self.param(n, "inversedy", seed).is_some_and(|v| v[0] != 0.0),
            _ => false,
        };
        // output alpha: the height, always before format version 5; from 5 on only when the
        // input2alpha bool is true (slot 1, or a function) — lab/py/normalalpha2.py
        let height_alpha = self.p.version < 5
            || match n.param("input2alpha") {
                Slot::Const(_) => true,
                Slot::Fn(_) => self.param(n, "input2alpha", seed).is_some_and(|v| v[0] != 0.0),
                _ => false,
            };
        let wrap = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        let ps = self.pixelsize(n, seed);
        let (sw, sh) = (src.w, src.h);
        let same = sw == w && sh == h;
        let (kx, ky) = (intensity * sw as f32 / 256.0 * ps.0, intensity * sh as f32 / 256.0 * ps.1);
        use rayon::prelude::*;
        let ky_signed = ky * if inv { -1.0 } else { 1.0 };
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, true) };
        o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y_u, row)| {
            let y = y_u as i64;
            let v = (y as f32 + 0.5) / h as f32;
            for (x_u, dst) in row.iter_mut().enumerate() {
                let x = x_u as i64;
                let (c, dx, dy) = if same {
                    let c = src.fetch(x, y, wrap)[0];
                    (c, c - src.fetch(x - 1, y, wrap)[0], c - src.fetch(x, y - 1, wrap)[0])
                } else {
                    let u = (x as f32 + 0.5) / w as f32;
                    let s = |u: f32, v: f32| src.bilinear_or(u, v, wrap, None, sfmt)[0];
                    let c = s(u, v);
                    (c, c - s(u - 1.0 / sw as f32, v), c - s(u, v - 1.0 / sh as f32))
                };
                let (vx, vy) = (-dx * kx, -dy * ky_signed);
                let l = (vx * vx + vy * vy + 1.0).sqrt();
                *dst = [vx / l * 0.5 + 0.5, vy / l * 0.5 + 0.5, 1.0 / l * 0.5 + 0.5, if height_alpha { c } else { 1.0 }];
            }
        });
        o
    }

    /// Blur: a separable box; each tap weighs its pixel's overlap with [−r, r], over 2r, with
    /// r = intensity × size / 256 (measured with impulses, lab/py/blurimpulse2.py).
    /// TODO: edges when not tiled (clamp assumed), pixelsize.
    fn blur(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let inten = self.param(n, "intensity", seed).map_or(10.0, |v| v[0]);
        let wrap = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        let ps = self.pixelsize(n, seed);
        // a larger input: the first (horizontal) pass fetches it at its own size — each fetch (a
        // single tap, or a pair's bilinear fetch at its fractional offset) at node-pixel offsets
        // from the node's centres; the second pass reads the node-size intermediate as usual
        // (lab/py/bigblur.py).
        let nat = self.images[n.inputs[0]].clone().expect("input computed");
        if (nat.w != w || nat.h != h) && nat.w >= w && nat.h >= h {
            let rx = inten * w as f32 / 256.0 * ps.0;
            let ry = inten * h as f32 / 256.0 * ps.1;
            let fmt = self.tex_format(n.inputs[0]);
            let (r1, along_x) = (rx, true);
            let (fe, fo) = (blur_fetches(r1, 0), blur_fetches(r1, 1));
            use rayon::prelude::*;
            // SAFETY: every pixel is written in `par_chunks_mut` below.
            let mut tmp = unsafe { Image::new_uninit(w, h, nat.color) };
            tmp.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
                let v = (y as f32 + 0.5) / h as f32;
                for (x, dst) in row.iter_mut().enumerate() {
                    let u = (x as f32 + 0.5) / w as f32;
                    let mut acc = [0.0f32; 4];
                    let par = if along_x { x } else { y };
                    for &(off, wt) in if par % 2 == 0 { &fe } else { &fo } {
                        let p = if along_x { nat.bilinear_or(u + off / w as f32, v, wrap, None, fmt) } else { nat.bilinear_or(u, v + off / h as f32, wrap, None, fmt) };
                        for c in 0..4 { acc[c] += p[c] * wt; }
                    }
                    *dst = acc;
                }
            });
            return {
                box_pass_parity(&tmp, &blur_taps(ry, 0), &blur_taps(ry, 1), (0, 1), wrap)
            };
        }
        let src = self.input_at(n.inputs[0], w, h);
        let rx = inten * w as f32 / 256.0 * ps.0;
        let ry = inten * h as f32 / 256.0 * ps.1;
        let tmp = box_pass_parity(&src, &blur_taps(rx, 0), &blur_taps(rx, 1), (1, 0), wrap);
        box_pass_parity(&tmp, &blur_taps(ry, 0), &blur_taps(ry, 1), (0, 1), wrap)
    }

    /// Warp: samples input1 at uv + intensity·(size/256)·(backward differences of the gradient
    /// input), measured (lab/py/warpfit.py). TODO: v9's leading word, pixelsize.
    /// The texture format a sampled input is read in: its node's storage format (UNORM ≤ 1
    /// interpolates in 16-bit integers: the texture unit).
    fn tex_format(&self, k: usize) -> u32 {
        self.p.nodes[k].format()
    }

    fn warp(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let inten = self.param(n, "intensity", seed).map_or(1.0, |v| v[0]);
        let wrap = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        let ps = self.pixelsize(n, seed);
        let fmt = self.tex_format(n.inputs[0]);
        let gfmt = self.tex_format(n.inputs[1]);
        // Inputs are read at their own size (the cooker only inserts an upscale for smaller ones): the
        // gradient's differences are one *gradient* texel apart, bilinear at the node's pixel centres,
        // scaled by the gradient's size (lab/py/warpbig.py: 64² warp, 128² gradient — exact, scale
        // 127.5 ≈ 128; the node's size and one node pixel gave 0.003). Same size: backward differences
        // of the texels, as before. The source is sampled at its own size too.
        // resized to the node first (old).
        let (src, grad) = {
            (self.images[n.inputs[0]].clone().expect("input computed"), self.images[n.inputs[1]].clone().expect("input computed"))
        };
        let (gw, gh) = (grad.w, grad.h);
        let (kx, ky) = (inten * gw as f32 / 256.0 * ps.0, inten * gh as f32 / 256.0 * ps.1);
        let gv = |p: [f32; 4]| -> f32 { if grad.color { p[3] } else { p[0] } };
        let same = gw == w && gh == h;
        use rayon::prelude::*;
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, n.color) };
        o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y_u, row)| {
            let y = y_u as i64;
            let v0 = (y as f32 + 0.5) / h as f32;
            for (x_u, dst) in row.iter_mut().enumerate() {
                let x = x_u as i64;
                let u0 = (x as f32 + 0.5) / w as f32;
                let (du, dv) = if same {
                    let c = gv(grad.fetch(x, y, wrap));
                    (kx * (c - gv(grad.fetch(x - 1, y, wrap))), ky * (c - gv(grad.fetch(x, y - 1, wrap))))
                } else {
                    let gs = |u: f32, v: f32| gv(grad.bilinear_or(u, v, wrap, None, gfmt));
                    let c = gs(u0, v0);
                    (kx * (c - gs(u0 - 1.0 / gw as f32, v0)), ky * (c - gs(u0, v0 - 1.0 / gh as f32)))
                };
                *dst = src.bilinear_or(u0 + du, v0 + dv, wrap, None, fmt);
            }
        });
        o
    }

    /// Directional warp: samples input1 at uv + intensity·h/256·(cos, sin) of the angle (turns),
    /// h = the intensity input (measured, lab/py/warpfit.py).
    fn directional_warp(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        // a larger source is sampled at its own size (as the warp's)
        let src = self.images[n.inputs[0]].clone().expect("input computed");
        let amount = {
            self.images[n.inputs[1]].clone().expect("input computed")
        };
        let afmt = self.tex_format(n.inputs[1]);
        let same = (amount.w, amount.h) == (w, h);
        // the default intensity is 10 (raw_copper 94, no intensity word: frozen 0.50 → 0.0007)
        let dflt: f32 = 10.0;
        let inten = self.param(n, "intensity", seed).map_or(dflt, |v| v[0]);
        let ang = self.param(n, "angle", seed).map_or(0.0, |v| v[0]) * std::f32::consts::TAU;
        let wrap = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        let ps = self.pixelsize(n, seed);
        // v9's third parameter (flags bit 7): an offset subtracted from the intensity input, so the
        // warp goes both ways (marble 21: 0.92, mean 0.31 → exact; as a multiplier or an angle:
        // no). Absent (older files): 0.
        let third = self.param(n, "v9third", seed).map(|v| v[0]);
        let dw3 = "sub";
        let (inten, ang, sub) = match (third, dw3) {
            (Some(t), "mul") => (inten * t, ang, 0.0),
            (Some(t), "sub") => (inten, ang, t),
            (Some(t), "ang") => (inten, ang + t * std::f32::consts::TAU, 0.0),
            _ => (inten, ang, 0.0),
        };
        let (dx, dy) = (ang.cos() * inten / 256.0 * ps.0, ang.sin() * inten / 256.0 * ps.1);
        let fmt = self.tex_format(n.inputs[0]);
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, n.color) };
        use rayon::prelude::*;
        o.px.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
            let v0 = (y as f32 + 0.5) / h as f32;
            let row_base = y * w;
            for x in 0..w {
                let u0 = (x as f32 + 0.5) / w as f32;
                let a = if same {
                    amount.px[row_base + x]
                } else {
                    amount.bilinear_or(u0, v0, wrap, None, afmt)
                };
                let m = if amount.color { a[3] } else { a[0] } - sub;
                let u = u0 + dx * m;
                let v = v0 + dy * m;
                row[x] = src.bilinear_or(u, v, wrap, None, fmt);
            }
        });
        o
    }

    /// Curve: cubic Bézier segments between points (position, left handle, right handle); gray
    /// has one curve, color five (luminance applied to R, G, B first, then R, G, B, A); an empty
    /// curve is the identity. Measured (lab/py/curvetest.py).
    fn curve(&mut self, n: &Node) -> Image {
        let (w, h) = n.size();
        let src = self.input_at(n.inputs[0], w, h);
        let curves = self.curve_points(n);
        // SAFETY: every pixel is written in `par_iter_mut` below.
        let mut out = unsafe { Image::new_uninit(w, h, n.color) };
        use rayon::prelude::*;
        let color = n.color;
        // byte3 bit 1 (seen in v8 files): the curve is evaluated along x — (x + ½)/w — and the input
        // is not read (orgu-kablo 151, 14.1 vk: a horizontal profile with a zero input).
        let along_x = n.b3 & 2 != 0;
        // the reference evaluates a curve through a table of 1025 values at x = i/1024, linearly
        // interpolated with the fraction in 1/256 steps (the texture unit's) — chinese_tile_ 45: a
        // point at (0.001, 0.114), input 42/65535 → 0.07481 (exact Bézier: 0.10809); 8 pixels 0.033
        // → exact, fewest 2-code pixels with 1/256 fractions.
        // unrounded fractions
        const LUT: usize = 1024;
        let luts: Vec<Vec<f32>> = curves.iter().map(|c| (0..=LUT).map(|i| bezier_curve(c, i as f32 / LUT as f32)).collect()).collect();
        let non_empty: Vec<bool> = curves.iter().map(|c| !c.is_empty()).collect();
        let eval = |ci: usize, x: f32| -> f32 {
            if !non_empty[ci] {
                return x;
            }
            let t = x.clamp(0.0, 1.0) * LUT as f32;
            let i = (t.floor() as usize).min(LUT - 1);
            let f = ((t - i as f32) * 256.0).round() / 256.0;
            luts[ci][i] + (luts[ci][i + 1] - luts[ci][i]) * f
        };
        if along_x {
            // Every row has identical X coordinates, so evaluate the curve once across 0..w and replicate rows.
            let first_row: Vec<[f32; 4]> = (0..w)
                .map(|x| {
                    let t = (x as f32 + 0.5) / w as f32;
                    if color {
                        let mut c = [t; 4];
                        for ch in 0..3 {
                            c[ch] = eval(0, c[ch]);
                        }
                        for ch in 0..4 {
                            c[ch] = eval(ch + 1, c[ch]);
                        }
                        c
                    } else {
                        Image::gray(eval(0, t))
                    }
                })
                .collect();
            out.px.par_chunks_mut(w.max(1)).for_each(|row| row.copy_from_slice(&first_row));
        } else if !color {
            out.px.par_iter_mut().zip(src.px.par_iter()).for_each(|(px, s)| {
                *px = Image::gray(eval(0, s[0]));
            });
        } else {
            out.px.par_iter_mut().zip(src.px.par_iter()).for_each(|(px, &s)| {
                let mut c = s;
                for ch in 0..3 {
                    c[ch] = eval(0, c[ch]);
                }
                for ch in 0..4 {
                    c[ch] = eval(ch + 1, c[ch]);
                }
                *px = c;
            });
        }
        out
    }

    /// A curve node's Bézier curves: one (gray) or five (colour: luminance, R, G, B, A), each a
    /// u32 count then its points (x, y, left handle, right handle), shared by the CPU path and
    /// try_gpu_curve.
    fn curve_points(&self, n: &Node) -> Vec<Vec<[f32; 6]>> {
        let p = self.p;
        let mut curves: Vec<Vec<[f32; 6]>> = vec![];
        let mut o = n.data;
        // each curve: u32 n, n points (own length; all 52 color curves of the Adobe corpus, e.g.
        // brushed-gold node 77 with empty R, G, B, A curves after a 4-point luminance curve)
        for _ in 0..(if n.color { 5 } else { 1 }) {
            let k = (p.w(o) as usize).min(n.count as usize);
            let pts = (0..k).map(|i| std::array::from_fn(|j| p.f(o + 4 + 24 * i + 4 * j))).collect();
            curves.push(pts);
            o += 4 + 24 * k;
        }
        curves
    }

    /// Distance: 1 − d/D, d = Euclidean distance in pixels to the nearest mask pixel (> 0.5), D =
    /// distance × size/256 (measured, lab/py/distprobe.py, distsrc.py). TODO: the mode bits, color
    /// alpha with combine.
    fn distance(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let mask = self.input_at(n.inputs[0], w, h);
        let src = n.inputs.get(1).map(|&k| self.input_at(k, w, h));
        // pixelsize weighs the axes: a pixel step counts 1/ps (isotropic ps = a radius × ps)
        let ps = self.pixelsize(n, seed);
        let wrap_x = n.b3 & 1 != 0;
        let wrap_y = n.b3 & 2 != 0;
        let inside: Vec<bool> = mask.px.iter().map(|p| (if mask.color { p[3] } else { p[0] }) > 0.5).collect();
        // sbsrender 14.1's distance: exact query positions, UNORM16 seeds,
        // a fused metric, metric modes (Euclidean / Manhattan / Chebyshev). 11.3 differs (NOTES
        // "Version difference"); default: 14.1 for every file version (the target engine, user
        // decision 2026-11-01).
        let mode14 = self.param(n, "mode", seed).map_or((n.flags >> 4) & 3, |v| v[0] as u32);
        let code = |v: usize, n: usize| -> f32 { ((v as f64 + 0.5) / n as f64 * 65535.0).round() as f32 };
        let dmax = self.param(n, "distance", seed).map_or(10.0, |v| v[0]) / 256.0;
        let inv = 1.0f32 / dmax;
        use rayon::prelude::*;
        let pos_x: Vec<f32> = (0..w).map(|p| (p as f32 + 0.5) / w as f32).collect();
        let pos_y: Vec<f32> = (0..h).map(|p| (p as f32 + 0.5) / h as f32).collect();
        let code_x: Vec<f32> = (0..w).map(|s| code(s, w) / 65535.0).collect();
        let code_y: Vec<f32> = (0..h).map(|s| code(s, h) / 65535.0).collect();
        let inv_ps0 = 1.0 / ps.0;
        let inv_ps1 = 1.0 / ps.1;
        // Pack seed coordinates `(sx, sy)` into a single `u32` (sentinel `u32::MAX`) to halve JFA
        // memory bandwidth and eliminate 64-bit `s % w` / `s / w` divisions inside the 9-tap loop.
        const EMPTY: u32 = u32::MAX;
        assert!(w <= u16::MAX as usize && h <= u16::MAX as usize && (w < u16::MAX as usize || h < u16::MAX as usize));
        #[inline(always)]
        fn pack_xy(x: usize, y: usize) -> u32 {
            (x as u32) | ((y as u32) << 16)
        }
        let qdelta_val = |px_val: f32, py_val: f32, packed: u32| -> (f32, f32) {
            let sx = (packed & 0xFFFF) as usize;
            let sy = (packed >> 16) as usize;
            let mut dx = px_val - code_x[sx];
            if wrap_x && dx.abs() > 0.5 { dx -= dx.signum(); }
            let mut dy = py_val - code_y[sy];
            if wrap_y && dy.abs() > 0.5 { dy -= dy.signum(); }
            (dx * inv_ps0, dy * inv_ps1)
        };
        // Selection contracts the Y square and addition; final falloff keeps the
        // existing unfused dot product (disttie: 12/12 bit-exact).
        let qd2_val = |px_val: f32, py_val: f32, packed: u32| -> f32 {
            let (du, dv) = qdelta_val(px_val, py_val, packed);
            match mode14 { 0 => du.mul_add(du, dv * dv), 1 => du.abs() + dv.abs(), _ => du.abs().max(dv.abs()) }
        };
        let qd_val = |px_val: f32, py_val: f32, packed: u32| -> f32 {
            let (du, dv) = qdelta_val(px_val, py_val, packed);
            match mode14 { 0 => du.mul_add(du, dv * dv).sqrt(), 1 => du.abs() + dv.abs(), _ => du.abs().max(dv.abs()) }
        };
        // Jump flooding. Strict improvement retains the first candidate at a tie.
        // Neighbour reads repeat on tiled axes and clamp on untiled axes.
        let mut near: Vec<u32> = Vec::with_capacity(w * h);
        // SAFETY: every element is initialized below before being read.
        unsafe { near.set_len(w * h); }
        near.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
            let base = y * w;
            let y_bits = (y as u32) << 16;
            for (x, dst) in row.iter_mut().enumerate() {
                *dst = if inside[base + x] { (x as u32) | y_bits } else { EMPTY };
            }
        });
        let mut next: Vec<u32> = Vec::with_capacity(w * h);
        // SAFETY: every element is written in `par_chunks_mut` on each pass before swap.
        unsafe { next.set_len(w * h); }
        let dirs = [(1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (-1, -1), (1, -1), (-1, 1)];
        let max_dim = w.max(h) as f32;
        let mut step = w.max(h) / 2;
        while step > 0 {
            let step_f = step as f32 / max_dim;
            let at = |origin: f32, d: i32, n: usize, wrap: bool| -> usize {
                // Jumps are in normalized coordinates, from the quantized current
                // position. Half-texel jumps on the shorter axis choose opposite
                // sides in the two image halves (varied probes).
                let uv = origin + d as f32 * step_f;
                let v = (uv * n as f32).floor() as i64;
                if wrap { v.rem_euclid(n as i64) as usize } else { v.clamp(0, n as i64 - 1) as usize }
            };
            let jump_x: Vec<[usize; 3]> = (0..w)
                .map(|x| [at(pos_x[x], -1, w, wrap_x), at(pos_x[x], 0, w, wrap_x), at(pos_x[x], 1, w, wrap_x)])
                .collect();
            let near_ref = &near;
            next.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, next_row)| {
                let py_val = pos_y[y];
                let py_off = [
                    at(py_val, -1, h, wrap_y) * w,
                    at(py_val, 0, h, wrap_y) * w,
                    at(py_val, 1, h, wrap_y) * w,
                ];
                let row_base = y * w;
                for x in 0..w {
                    let px_val = pos_x[x];
                    let k = row_base + x;
                    let mut best_idx = near_ref[k];
                    let mut best = if best_idx == EMPTY { f32::INFINITY } else { qd2_val(px_val, py_val, best_idx) };
                    let jx = jump_x[x];
                    for &(dx, dy) in &dirs {
                        let q = near_ref[py_off[(dy + 1) as usize] + jx[(dx + 1) as usize]];
                        if q == EMPTY || q == best_idx { continue; }
                        let d = qd2_val(px_val, py_val, q);
                        if d < best { best = d; best_idx = q; }
                    }
                    next_row[x] = best_idx;
                }
            });
            std::mem::swap(&mut near, &mut next);
            step /= 2;
        }
        let _ = pack_xy;
        let color = n.color;
        let combine = n.flags & 2 != 0;
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, color) };
        o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y, row)| {
            let py_val = pos_y[y];
            let row_base = y * w;
            for (x, dst) in row.iter_mut().enumerate() {
                let k = row_base + x;
                let nk_packed = near[k];
                let (within, v) = if nk_packed == EMPTY {
                    (false, 0.0)
                } else {
                    let d = if inside[k] { 0.0 } else { qd_val(pos_x[x], py_val, nk_packed) };
                    (d < dmax, (-d).mul_add(inv, 1.0).max(0.0))
                };
                *dst = match &src {
                    // with a source (measured, lab/py/distsrc.py): combine → source at the nearest mask
                    // pixel × (1 − d/D); otherwise that source within D, the source here beyond
                    Some(s) => {
                        let nk = if nk_packed == EMPTY {
                            usize::MAX
                        } else {
                            ((nk_packed >> 16) as usize) * w + ((nk_packed & 0xFFFF) as usize)
                        };
                        let c = if combine {
                            let p = if nk == usize::MAX { s.px[k] } else { s.px[nk] };
                            // color: the falloff goes to alpha only; rgb as without combine
                            let q = if within { p } else { s.px[k] };
                            if color { [q[0], q[1], q[2], p[3] * v] } else { p.map(|x| x * v) }
                        } else if within {
                            s.px[nk]
                        } else {
                            s.px[k]
                        };
                        if color { c } else { Image::gray(c[0]) }
                    }
                    _ => if color { [v, v, v, 1.0] } else { Image::gray(v) },
                };
            }
        });
        o
    }

    /// Emboss: s = intensity·(size/256)·(bx cos 2πa + by sin 2πa) with backward differences of the
    /// height; rgb += s·highlight where s > 0, s·(1 − shadow) where s < 0 (measured,
    /// lab/py/embossprobe*.py). TODO: pixelsize, alpha.
    fn emboss(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let src = self.input_at(n.inputs[0], w, h);
        // a larger height is read at its own size (as the normal's: input-texel differences,
        // bilinear at the node's centres, scaled by its size)
        let hgt = self.images[n.inputs[1]].clone().expect("input computed");
        let hfmt = self.tex_format(n.inputs[1]);
        let inten = self.param(n, "intensity", seed).map_or(5.0, |v| v[0]);
        let ang = self.param(n, "lightangle", seed).map_or(0.0, |v| v[0]) * std::f32::consts::TAU;
        let hl = self.param(n, "highlight", seed).unwrap_or(vec![1.0; 4]);
        let sh = self.param(n, "shadow", seed).unwrap_or(vec![0.0, 0.0, 0.0, 1.0]);
        let wrap = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        let ps = self.pixelsize(n, seed);
        let (hw, hh) = (hgt.w, hgt.h);
        let same = hw == w && hh == h;
        let (kx, ky) = (inten * hw as f32 / 256.0 * ps.0, inten * hh as f32 / 256.0 * ps.1);
        let (ca, sa) = (ang.cos(), ang.sin());
        let hv = |p: [f32; 4]| -> f32 { if hgt.color { p[3] } else { p[0] } };
        let g = |x: i64, y: i64| -> f32 { hv(hgt.fetch(x, y, wrap)) };
        use rayon::prelude::*;
        let color = n.color;
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, color) };
        o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y_u, row)| {
            let y = y_u as i64;
            let v = (y as f32 + 0.5) / h as f32;
            let row_base = y_u * w;
            for (x_u, dst) in row.iter_mut().enumerate() {
                let x = x_u as i64;
                let (gx, gy) = if same {
                    let c = g(x, y);
                    (c - g(x - 1, y), c - g(x, y - 1))
                } else {
                    let u = (x as f32 + 0.5) / w as f32;
                    let b = |u: f32, v: f32| hv(hgt.bilinear_or(u, v, wrap, None, hfmt));
                    let c = b(u, v);
                    (c - b(u - 1.0 / hw as f32, v), c - b(u, v - 1.0 / hh as f32))
                };
                let s = kx * gx * ca + ky * gy * sa;
                let p = src.px[row_base + x_u];
                *dst = if color {
                    let mut q = p;
                    for ch in 0..3 {
                        let col = if s > 0.0 { hl[ch] } else { 1.0 - sh[ch] };
                        q[ch] = p[ch] + s * col;
                    }
                    q
                } else {
                    let col = if s > 0.0 { hl[0] } else { 1.0 - sh[0] };
                    Image::gray(p[0] + s * col)
                };
            }
        });
        o
    }

    /// Sharpen: x + intensity·(4x − the four neighbours) (measured with an impulse).
    fn sharpen(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        // a larger input: neighbours one input texel apart, bilinear at the node's centres
        let nat = self.images[n.inputs[0]].clone().expect("input computed");
        let sfmt = self.tex_format(n.inputs[0]);
        let larger = nat.w != w || nat.h != h;
        let src = self.input_at(n.inputs[0], w, h);
        let inten = self.param(n, "intensity", seed).map_or(1.0, |v| v[0]);
        let wrap = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        let ps = self.pixelsize(n, seed);
        use rayon::prelude::*;
        let color = n.color;
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, color) };
        o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y_u, row)| {
            let y = y_u as i64;
            let vv = (y as f32 + 0.5) / h as f32;
            let (ox, oy) = (1.0 / nat.w as f32, 1.0 / nat.h as f32);
            for (x_u, dst) in row.iter_mut().enumerate() {
                let x = x_u as i64;
                let (c, l, r, u, d) = if larger {
                    let uu = (x as f32 + 0.5) / w as f32;
                    let b = |u: f32, v: f32| nat.bilinear_or(u, v, wrap, None, sfmt);
                    (b(uu, vv), b(uu - ox, vv), b(uu + ox, vv), b(uu, vv - oy), b(uu, vv + oy))
                } else {
                    (src.fetch(x, y, wrap), src.fetch(x - 1, y, wrap), src.fetch(x + 1, y, wrap), src.fetch(x, y - 1, wrap), src.fetch(x, y + 1, wrap))
                };
                *dst = if color {
                    let mut q = [0.0; 4];
                    for ch in 0..4 {
                        // pixelsize weighs each axis' second difference (lab/py/pixsizeprobe3.py)
                        q[ch] = c[ch] + inten * ((2.0 * c[ch] - l[ch] - r[ch]) * ps.0 + (2.0 * c[ch] - u[ch] - d[ch]) * ps.1);
                    }
                    q
                } else {
                    Image::gray(c[0] + inten * ((2.0 * c[0] - l[0] - r[0]) * ps.0 + (2.0 * c[0] - u[0] - d[0]) * ps.1))
                };
            }
        });
        o
    }

    /// Gradient (dynamic): input2 sampled bilinearly at (input1, coordinate), or (coordinate,
    /// input1) when vertical (byte3 bit 3); both mapped to texel centres, t → (t (n−1) + ½) / n
    /// (measured, lab/py/dynfit.py). TODO: addressing repeat (wraps t here).
    fn dyn_gradient(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let src = self.input_at(n.inputs[0], w, h);
        use rayon::prelude::*;
        let grad = self.images[n.inputs[1]].clone().expect("input computed");
        let gfmt = self.tex_format(n.inputs[1]);
        let coord = self.param(n, "coordinate", seed).map_or(0.0, |v| v[0]);
        let vertical = n.b3 & 8 != 0;
        let repeat = n.b3 & 1 != 0;
        let color = n.color;
        // SAFETY: every pixel is written in `par_iter_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, color) };
        o.px.par_iter_mut().enumerate().for_each(|(k, dst)| {
            let p = src.px[k];
            let t = if src.color { p[3] } else { p[0] };
            let t = if repeat { t.rem_euclid(1.0) } else { t.clamp(0.0, 1.0) };
            let (a, b) = if vertical { (coord, t) } else { (t, coord) };
            let u = (a * (grad.w as f32 - 1.0) + 0.5) / grad.w as f32;
            let v = (b * (grad.h as f32 - 1.0) + 0.5) / grad.h as f32;
            let c = grad.bilinear_or(u, v, (repeat, repeat), None, gfmt);
            *dst = if color { c } else { Image::gray(c[0]) };
        });
        o
    }

    /// Directional motion blur.  The GPU implements an off-axis box by
    /// shearing to a dominant-axis coordinate system, applying the regular
    /// one-dimensional box, and shearing back.  Its bilinear texture units
    /// round interpolation weights (not coordinates) to 1/256.
    /// Legacy motion blur (op 0x12/0x13, Designer's old "motionblur" atomic; inputs input1, inputgradient;
    /// intensity, shiftangle): per pixel, six equal texture-unit samples at (-2.5..2.5)/6 of a segment
    /// along the backward-difference slope of the gradient input (alpha for color, R for gray; read at
    /// its own size, scaled by gw*ps.x, gh*ps.y), rotated by shiftangle*2π, with UV length
    /// intensity*|slope|*1.005/128 (= step 0.335*intensity/256). Measured exact on synthetic 1D/2D/edge
    /// probes (lab/py/legmb.py, scratch/t/lmb/lmb_edges.py) and frozen nian-lun 264.
    fn legacy_motion_blur(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let src = self.images[n.inputs[0]].clone().expect("input computed");
        let grad = match n.inputs.get(1) {
            Some(&k) if k < self.images.len() => { self.images[k].clone().expect("input computed") },
            _ => return self.input_at(n.inputs[0], w, h).as_ref().clone(),
        };
        let sfmt = self.tex_format(n.inputs[0]);
        let gfmt = self.tex_format(n.inputs[1]);
        let inten = self.param(n, "intensity", seed).map_or(1.0, |v| v[0]);
        let shift = self.param(n, "shiftangle", seed).map_or(0.0, |v| v[0]) * std::f32::consts::TAU;
        let wrap = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        let ps = self.pixelsize(n, seed);
        let fac: f32 = 1.005;
        let (gw, gh) = (grad.w, grad.h);
        let same = gw == w && gh == h;
        let gv = |p: [f32; 4]| -> f32 { if grad.color { p[3] } else { p[0] } };
        let (cs, ss) = (shift.cos(), shift.sin());
        let scale = inten * fac / 128.0;
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, n.color) };
        use rayon::prelude::*;
        o.px.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
            let y = y as i64;
            let cv = (y as f32 + 0.5) / h as f32;
            for x in 0..w as i64 {
                let cu = (x as f32 + 0.5) / w as f32;
                let (dx, dy) = if same {
                    let c = gv(grad.fetch(x, y, wrap));
                    (c - gv(grad.fetch(x - 1, y, wrap)), c - gv(grad.fetch(x, y - 1, wrap)))
                } else {
                    let gs = |u: f32, v: f32| gv(grad.bilinear_or(u, v, wrap, None, gfmt));
                    let c = gs(cu, cv);
                    (c - gs(cu - 1.0 / gw as f32, cv), c - gs(cu, cv - 1.0 / gh as f32))
                };
                let (gx, gy) = (dx * gw as f32 * ps.0, dy * gh as f32 * ps.1);
                let (ux, uy) = ((gx * cs - gy * ss) * scale, (gx * ss + gy * cs) * scale);
                if n.color {
                    let mut acc = [0.0f32; 4];
                    for i in 0..6 {
                        let t = (i as f32 + 0.5) / 6.0 - 0.5;
                        let p = src.bilinear_or(cu + t * ux, cv + t * uy, wrap, None, sfmt);
                        for c in 0..4 { acc[c] += p[c]; }
                    }
                    row[x as usize] = acc.map(|v| v / 6.0);
                } else {
                    let mut acc = 0.0f32;
                    for i in 0..6 {
                        let t = (i as f32 + 0.5) / 6.0 - 0.5;
                        acc += src.bilinear_or(cu + t * ux, cv + t * uy, wrap, None, sfmt)[0];
                    }
                    row[x as usize] = Image::gray(acc / 6.0);
                }
            }
        });
        o
    }

    fn motion_blur(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let src = self.input_at(n.inputs[0], w, h);
        let inten = self.param(n, "intensity", seed).map_or(10.0, |v| v[0]);
        let ang = self.param(n, "angle", seed).map_or(0.0, |v| v[0]) * std::f32::consts::TAU;
        let wrap = (n.b3 & 1 != 0, n.b3 & 2 != 0);
        let ps = self.pixelsize(n, seed);
        let r = inten * w as f32 / 256.0;
        let (dx, dy) = (ang.cos() * ps.0, ang.sin() * ps.1);
        // Ties choose Y, as measured at exactly 45 degrees.
        let y_major = dy.abs() >= dx.abs();
        let major = if y_major { dy.abs() } else { dx.abs() };
        if major == 0.0 {
            return (*src).clone();
        }
        let axis_aligned = dx.abs().min(dy.abs()) < 1e-6;
        // On an exact axis, pixelsize scales the entire radius. The half-texel
        // shear correction applies only off-axis (strict_xf/probe/motion.sbsar).
        let radius = if axis_aligned {
            r * major
        } else { 0.5 + (r - 0.5) * major };
        let taps = box_taps(radius);
        let fmt = self.tex_format(n.inputs[0]);
        let tex = |img: &Image, u: f32, v: f32| -> [f32; 4] {
            img.bilinear_or(u, v, wrap, None, fmt)
        };
        // SD does not build the two shear passes for the one-/three-tap
        // kernels.  It samples each major-axis tap directly instead.  This
        // also preserves the established axis-aligned path.
        if taps.len() <= 3 || axis_aligned {
            let color = n.color;
            // SAFETY: every pixel is written in `par_chunks_mut` below.
            let mut o = unsafe { Image::new_uninit(w, h, color) };
            use rayon::prelude::*;
            o.px.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
                for x in 0..w {
                    if color {
                        let mut acc = [0.0f32; 4];
                        for &(t, wt) in &taps {
                            let t = t as f32;
                            let (ox, oy) = (t * dx / major, t * dy / major);
                            let u = (x as f32 + 0.5 + ox) / w as f32;
                            let v = (y as f32 + 0.5 + oy) / h as f32;
                            // Exact axes retain the historical point path.  The
                            // small off-axis kernel still goes through the GPU
                            // texture unit, whose bilinear fractions are 1/256.
                            let p = if axis_aligned { src.bilinear(u, v, wrap) }
                                    else { src.bilinear_256(u, v, wrap) };
                            for c in 0..4 { acc[c] += p[c] * wt; }
                        }
                        row[x] = acc;
                    } else {
                        let mut acc = 0.0f32;
                        for &(t, wt) in &taps {
                            let t = t as f32;
                            let (ox, oy) = (t * dx / major, t * dy / major);
                            let u = (x as f32 + 0.5 + ox) / w as f32;
                            let v = (y as f32 + 0.5 + oy) / h as f32;
                            let p = if axis_aligned { src.bilinear(u, v, wrap) }
                                    else { src.bilinear_256(u, v, wrap) };
                            acc += p[0] * wt;
                        }
                        row[x] = Image::gray(acc);
                    }
                }
            });
            return o;
        }
        use rayon::prelude::*;
        let color = n.color;
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(w, h, color) };
        // the sheared image continues past the seam (quilt node 200, tiled, 157.5°: the wrapped
        // sheared image put a 0.15 error on the seam columns; continued: 0.0014).
        // on an untiled minor axis the sheared image is wider than the node by the largest shear
        // (silk_from_bitmap 109: 45°, 2048², x untiled — clamped to w columns the unshear lost the
        // left edge's band below row ~1050, max 1.0; GPU and CPU engines agree).
        let ext = if y_major { !wrap.0 } else { !wrap.1 };
        let ep = if ext {
            let smax = if y_major { h as f32 * 0.5 * (dx / dy).abs() } else { w as f32 * 0.5 * (dy / dx).abs() };
            smax.ceil() as usize + 2
        } else { 0 };
        let (bw, bh) = if y_major { (w + 2 * ep, h) } else { (w, h + 2 * ep) };
        let t_min = taps.iter().map(|&(t, _)| t).min().unwrap_or(0);
        let t_max = taps.iter().map(|&(t, _)| t).max().unwrap_or(0);
        let tap_span = (t_max - t_min) as usize;
        let blurred = {
            // Sample each sheared major-axis line once per thread instead of resampling per tap.
            // SAFETY: every pixel is written across disjoint rows/columns below.
            let mut b = unsafe { Image::new_uninit(bw, bh, color) };
            if y_major {
                struct SyncPx(*mut [f32; 4]);
                unsafe impl Sync for SyncPx {}
                let dst = SyncPx(b.px.as_mut_ptr());
                let dst_ref = &dst;
                let line_len = bh + tap_span;
                (0..bw).into_par_iter().for_each_init(
                    || vec![[0.0f32; 4]; line_len],
                    |line, bx| {
                        let x = bx as f32 - ep as f32;
                        for (i, slot) in line.iter_mut().enumerate() {
                            let yy = (i as i64 + t_min) as f32;
                            let sh = (yy + 0.5 - h as f32 * 0.5) * dx / dy;
                            let u = (x + 0.5 + sh) / w as f32;
                            let v = (yy + 0.5) / h as f32;
                            *slot = tex(&src, u, v);
                        }
                        let base = dst_ref.0;
                        if color {
                            for by in 0..bh {
                                let mut acc = [0.0f32; 4];
                                for &(t, wt) in &taps {
                                    let p = line[(by as i64 + t - t_min) as usize];
                                    for c in 0..4 { acc[c] += p[c] * wt; }
                                }
                                // SAFETY: `bx` is unique per parallel iteration, so `by * bw + bx` is disjoint.
                                unsafe { *base.add(by * bw + bx) = acc; }
                            }
                        } else {
                            for by in 0..bh {
                                let mut acc = 0.0f32;
                                for &(t, wt) in &taps {
                                    acc += line[(by as i64 + t - t_min) as usize][0] * wt;
                                }
                                // SAFETY: `bx` is unique per parallel iteration, so `by * bw + bx` is disjoint.
                                unsafe { *base.add(by * bw + bx) = Image::gray(acc); }
                            }
                        }
                    },
                );
            } else {
                let line_len = bw + tap_span;
                b.px.par_chunks_mut(bw.max(1)).enumerate().for_each_init(
                    || vec![[0.0f32; 4]; line_len],
                    |line, (by, row)| {
                        let y = by as f32 - ep as f32;
                        for (i, slot) in line.iter_mut().enumerate() {
                            let xx = (i as i64 + t_min) as f32;
                            let sh = (xx + 0.5 - w as f32 * 0.5) * dy / dx;
                            let u = (xx + 0.5) / w as f32;
                            let v = (y + 0.5 + sh) / h as f32;
                            *slot = tex(&src, u, v);
                        }
                        if color {
                            for bx in 0..bw {
                                let mut acc = [0.0f32; 4];
                                for &(t, wt) in &taps {
                                    let p = line[(bx as i64 + t - t_min) as usize];
                                    for c in 0..4 { acc[c] += p[c] * wt; }
                                }
                                row[bx] = acc;
                            }
                        } else {
                            for bx in 0..bw {
                                let mut acc = 0.0f32;
                                for &(t, wt) in &taps {
                                    acc += line[(bx as i64 + t - t_min) as usize][0] * wt;
                                }
                                row[bx] = Image::gray(acc);
                            }
                        }
                    },
                );
            }
            b
        };
        o.px.par_chunks_mut(w).enumerate().for_each(|(y, row)| {
            for x in 0..w {
                let s = if y_major {
                    (y as f32 + 0.5 - h as f32 * 0.5) * dx / dy
                } else {
                    (x as f32 + 0.5 - w as f32 * 0.5) * dy / dx
                };
                let (u, v) = if ep == 0 {
                    if y_major {
                        ((x as f32 + 0.5 - s) / w as f32, (y as f32 + 0.5) / h as f32)
                    } else {
                        ((x as f32 + 0.5) / w as f32, (y as f32 + 0.5 - s) / h as f32)
                    }
                } else if y_major {
                    ((x as f32 + ep as f32 + 0.5 - s) / bw as f32, (y as f32 + 0.5) / h as f32)
                } else {
                    ((x as f32 + 0.5) / w as f32, (y as f32 + ep as f32 + 0.5 - s) / bh as f32)
                };
                row[x] = tex(&blurred, u, v);
            }
        });
        o
    }

    fn gradient_map(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let src = self.input_at(n.inputs[0], w, h);
        let v8w_param = self.param(n, "v8word", seed).and_then(|v| v.first().copied()).unwrap_or(0.0);
        let p = self.p;
        let b3 = n.b3;
        let has_v8w = p.version >= 8 && b3 & 2 != 0;
        let repeat = if p.version >= 8 { b3 & 8 != 0 } else { b3 & 4 != 0 };
        let mid = b3 & 1 != 0;
        let keys = self.gradient_keys(n);
        // keys interpolate linearly when byte3 bit 0 (midpoints) is set, with smoothstep otherwise
        // (the midpoint value has no effect); v8+ files interpolate linearly without the bit
        // v8+ with byte3 bit 0: smoothstep too (nian-lun 213, keys 0/0.33/0.67/1: input 0.9626 →
        // 0.9647 = smoothstep, linear gave 0.886; 213/243 0.098 → 1/255).
        let smooth = mid == (p.version >= 8);
        let v8w = if has_v8w { v8w_param } else { 0.0 };
        // Default LUT storage (cx/gmv8_2/REPORT.md, diag_gm_edge):
        // - v8+ with v8word (byte3 bit 1), any node format: unclamped 1024-texel f32 LUT built by
        //   `build_v8_lut` (phantom flat endpoints, EPS = 0.5/1023 key snapping, de Casteljau +
        //   warm-started Newton/midpoint solver), quantized once at node output.
        // - 16F/32F without v8word (fmt >= 2): unclamped 1024-texel f32 LUT (16F outputs truncate
        //   toward zero on the render target).
        // - UNORM8/16 without v8word (fmt <= 1): 256-texel UNORM16 LUT interpolated in 16-bit ints.
        use rayon::prelude::*;
        let color = n.color;
        if has_v8w || n.format() >= 2 {
            let lut_f32 = gradient_lut_f32(&keys, has_v8w, v8w, smooth);
            let is_f16 = n.format() == 2;
            // SAFETY: every pixel is written in `par_iter_mut` below.
            let mut out = unsafe { Image::new_uninit(w, h, color) };
            out.px.par_iter_mut().enumerate().for_each(|(k, dst)| {
                let s = src.px[k];
                let x = if src.color { s[3] } else { s[0] };
                let mut c = sample_f32_lut(&lut_f32, x, repeat);
                if is_f16 {
                    c = c.map(crate::image::half_trunc);
                }
                *dst = if color { c } else { Image::gray(c[0]) };
            });
            return out;
        }
        let t = gradient_lut16(&keys, v8w, smooth, 256);
        let nl = t.len();
        let nf = nl as f32;
        // SAFETY: every pixel is written in `par_iter_mut` below.
        let mut out = unsafe { Image::new_uninit(w, h, color) };
        out.px.par_iter_mut().enumerate().for_each(|(k, dst)| {
            let s = src.px[k];
            // measured: a color input is mapped by its alpha
            let x_raw = if src.color { s[3] } else { s[0] };
            let x = if x_raw.is_finite() { x_raw } else { 0.0 };
            let (i0, i1, f) = if repeat {
                let coord = x.mul_add((nf - 1.0) / nf, 0.5 / nf).rem_euclid(1.0);
                let u = coord * nf - 0.5;
                if u < 0.0 {
                    (nl - 1, 0, u + 1.0)
                } else if u >= (nl - 1) as f32 {
                    (nl - 1, 0, u - (nl - 1) as f32)
                } else {
                    let i = u.floor() as usize;
                    (i, i + 1, u - i as f32)
                }
            } else {
                let coord = x.clamp(0.0, 1.0).mul_add((nf - 1.0) / nf, 0.5 / nf);
                let u = coord * nf - 0.5;
                let i = (u.floor().max(0.0) as usize).min(nl - 2);
                (i, i + 1, u - i as f32)
            };
            let wt = ((f * 256.0) as f64 + 0.5).floor().clamp(0.0, 256.0) as u32;
            let inv_wt = 256 - wt;
            *dst = if color {
                std::array::from_fn(|ch| ((t[i0][ch] * inv_wt + t[i1][ch] * wt + 128) >> 8) as f32 / 65535.0)
            } else {
                Image::gray(((t[i0][0] * inv_wt + t[i1][0] * wt + 128) >> 8) as f32 / 65535.0)
            };
        });
        out
    }

    /// A gradient map's keys, sorted by position: float keys (byte3 bit 2 from v8 on, bit 1
    /// before) or 16-bit positions with 8-bit colours / 16-bit grays; byte3 bit 0 adds a
    /// midpoint to each key (shared by the CPU path and try_gpu_gradient_map).
    fn gradient_keys(&self, n: &Node) -> Vec<(f32, [f32; 4])> {
        let p = self.p;
        let b3 = n.b3;
        let floats_keys = if p.version >= 8 { b3 & 4 != 0 } else { b3 & 2 != 0 };
        let mid = b3 & 1 != 0;
        let mut keys: Vec<(f32, [f32; 4])> = vec![];
        let mut o = n.data;
        for _ in 0..n.count {
            if floats_keys {
                let pos = p.f(o);
                let c = if n.color { [p.f(o + 4), p.f(o + 8), p.f(o + 12), p.f(o + 16)] } else { Image::gray(p.f(o + 4)) };
                keys.push((pos, c));
                o += 4 * ((if n.color { 5 } else { 2 }) + mid as usize);
            } else {
                let b = p.bytes(o, 8);
                let pos = u16::from_le_bytes([b[0], b[1]]) as f32 / 65535.0;
                let c = if n.color {
                    [b[2] as f32 / 255.0, b[3] as f32 / 255.0, b[4] as f32 / 255.0, b[5] as f32 / 255.0]
                } else {
                    Image::gray(u16::from_le_bytes([b[2], b[3]]) as f32 / 65535.0)
                };
                keys.push((pos, c));
                o += (if n.color { 6 } else { 4 }) + if mid { 2 } else { 0 };
            }
        }

        keys.sort_by(|a, b| a.0.total_cmp(&b.0));
        keys
    }

    /// Supply the image of image input `uid` (any size, RGBA f32 as decoded from the file).
    /// `format` is the storage of the file: 0 8-bit, 1 16-bit, 3 float.
    pub fn set_image(&mut self, uid: u32, img: Image, format: u32) {
        self.image_inputs.insert(uid, (std::sync::Arc::new(img), format));
    }

    fn bitmap(&mut self, n: &Node) -> Image {
        let (w, h) = n.size();
        let p = self.p;
        if n.b3 == 0 {
            if let Some((img, sf)) = self.image_inputs.get(&(n.data as u32)).cloned() {
                return input_image(&img, sf, n.color, n.format(), w, h);
            }
            // graph input image: no image is given, use its default (v8+) or transparent black
            let v = self.inputs.get(&(n.data as u32)).map(|v| v.fv()).unwrap_or([0.0; 4]);
            return Image::new(w, h, n.color, if n.color { v } else { Image::gray(v[0]) });
        }
        if n.data == 0 {
            // missing embedded bitmap resource (null block offset, e.g. test-2-twm node 800): black
            return Image::new(w, h, n.color, if n.color { [0.0; 4] } else { Image::gray(0.0) });
        }
        let b3 = n.b3;
        if b3 & 8 != 0 {
            let len = p.w(n.data) as usize;
            let jpg = p.bytes(n.data + 4, len);
            let mut img = match decode_jpeg(jpg) {
                Ok(d) => from_jpeg(&d, n.color),
                Err(e) => {
                    self.unsupported(n.index, format!("jpeg: {e}"));
                    return Image::new(w, h, n.color, [0.0; 4]);
                }
            };
            if n.data2 != 0 {
                let len2 = p.w(n.data2) as usize;
                if let Ok(a) = decode_jpeg(p.bytes(n.data2 + 4, len2)) {
                    let a = from_jpeg(&a, false);
                    for (q, s) in img.px.iter_mut().zip(&a.px) {
                        q[3] = s[0];
                    }
                }
            }
            return img.resized(w, h);
        }
        let ch = match b3 & 3 {
            1 => 1,
            2 => 3,
            _ => 4,
        };
        let bpc = if b3 & 0x20 != 0 { 4 } else if b3 & 0x14 != 0 { 2 } else { 1 };
        let raw = p.bytes(n.data, w * h * ch * bpc);
        // SAFETY: every pixel is written in `par_iter_mut` below.
        let mut img = unsafe { Image::new_uninit(w, h, n.color) };
        let is_f16 = b3 & 0x10 != 0;
        use rayon::prelude::*;
        img.px.par_iter_mut().enumerate().for_each(|(k, dst)| {
            let mut c = [0.0, 0.0, 0.0, 1.0];
            for j in 0..ch {
                let o = (k * ch + j) * bpc;
                c[j] = match bpc {
                    4 => f32::from_le_bytes(raw[o..o + 4].try_into().unwrap()),
                    2 if is_f16 => f16_to_f32(u16::from_le_bytes([raw[o], raw[o + 1]])),
                    2 => u16::from_le_bytes([raw[o], raw[o + 1]]) as f32 / 65535.0,
                    _ => raw[o] as f32 / 255.0,
                };
            }
            if ch == 1 {
                c = Image::gray(c[0]);
            }
            *dst = c;
        });
        img
    }

    fn pixel_processor(&mut self, n: &Node, seed: u32) -> Image {
        let (w, h) = n.size();
        let f = self.func(n.data);
        if n.flags >> 16 != 0 {
            // value processor: one evaluation, read by others with op 3
            let mut vars = std::mem::take(&mut self.node_vars);
            let srcs: Vec<std::sync::Arc<Image>> = n.inputs.iter().filter_map(|&k| if k < self.images.len() { self.images[k].clone().or_else(|| Some(std::sync::Arc::new(Image::new(1, 1, true, [0.0; 4])))) } else { Some(std::sync::Arc::new(Image::new(1, 1, true, [0.0; 4]))) }).collect();
            let state = pixel_seed(seed, [0.0, 0.0]);
            let mut env = NodeEnv { rt: self, state, pos: [0.5, 0.5], number: 0.0, size: [w as f32, h as f32], writes: Vec::new(), srcs, vp: true, filter: 0 };
            let v = Eval::run_with_vars(&f, &mut env, &mut vars);
            let writes = std::mem::take(&mut env.writes);
            self.node_vars = vars;
            for (slot, w) in writes {
                self.vp_slots.insert(slot, w);
            }
            self.vp.insert(n.index, v);
            return Image::new(1, 1, n.color, [0.0; 4]);
        }
        let srcs: Vec<std::sync::Arc<Image>> = n.inputs.iter().map(|&k| if k < self.images.len() { self.images[k].clone().unwrap_or_else(|| std::sync::Arc::new(Image::new(1, 1, true, [0.0; 4]))) } else { std::sync::Arc::new(Image::new(1, 1, true, [0.0; 4])) }).collect();
        let node_vars = self.node_vars.clone();
        let refs: Vec<&Image> = srcs.iter().map(|a| a.as_ref()).collect();
        let fmts: Vec<u32> = n.inputs.iter().map(|&k| if k < self.p.nodes.len() { self.tex_format(k) } else { 3 }).collect();
        // samples tile on both axes whatever byte3 says (scratch/pp2/samp3.py)
        let wrap = (true, true);
        let rt: &Runtime = self;
        // registers that are the same at every pixel: computed at the first pixel, then reused
        let inv = f.pixel_invariant();
        let prefill = {
            let pos = [0.5 / w as f32, 0.5 / h as f32];
            let mut env = PixEnv { rt, size: [w as f32, h as f32], srcs: &refs, fmts: &fmts, wrap, pos, state: pixel_seed(seed, pos), written: None, filter: 0 };
            Eval::run_capture(&f, &mut env, &mut node_vars.clone(), &inv).1
        };
        use rayon::prelude::*;
        let color = n.color;
        let size = [w as f32, h as f32];
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut out = unsafe { Image::new_uninit(w, h, color) };
        out.px.par_chunks_mut(w.max(1)).enumerate().for_each_init(
            || (Vec::with_capacity(node_vars.len()), crate::vm::EvalBufs::new_prefilled(&f, &prefill)),
            |(vars, bufs), (y, row)| {
                let py = (y as f32 + 0.5) / h as f32;
                for (x, dst) in row.iter_mut().enumerate() {
                    vars.clear();
                    vars.extend_from_slice(&node_vars);
                    let pos = [(x as f32 + 0.5) / w as f32, py];
                    let mut env = PixEnv { rt, size, srcs: &refs, fmts: &fmts, wrap, pos, state: pixel_seed(seed, pos), written: None, filter: 0 };
                    let v = Eval::run_prefilled_in(&f, &mut env, vars, &prefill, bufs);
                    let c = v.fv();
                    *dst = if color {
                        if v.n() >= 4 { c } else if v.n() == 3 { [c[0], c[1], c[2], 1.0] } else { [c[0], c[0], c[0], 1.0] }
                    } else {
                        Image::gray(c[0])
                    };
                }
            },
        );
        out
    }
}

/// Squared Euclidean distance to the nearest true pixel and that pixel's index; wrapping works on
/// lines tripled end to end.
/// An embedded JPEG as sbsrender decodes it (crate::jpeg); files it can't take (progressive…)
/// fall back to zune-jpeg.
fn decode_jpeg(b: &[u8]) -> Result<crate::jpeg::Decoded, String> {
    crate::jpeg::decode(b).or_else(|_| {
        let mut decoder = zune_jpeg::JpegDecoder::new(std::io::Cursor::new(b));
        let px = decoder.decode().map_err(|e| e.to_string())?;
        let (w, h) = decoder.dimensions().ok_or("a JPEG without a size")?;
        let ch = px.len() / (w * h).max(1);
        if !matches!(ch, 1 | 3) || px.len() != w * h * ch {
            return Err(format!("a JPEG with {ch} channels"));
        }
        Ok(crate::jpeg::Decoded { w, h, ch, px })
    })
}

/// y of a curve at x: the segment holding x, its cubic Bézier solved for t by bisection. Before the
/// first point and after the last, SD adds end points at x = 0 and 1 with the first/last y, the
/// handles as controls (measured, lab/py/curveends.py).
fn bezier_curve(pts: &[[f32; 6]], x: f32) -> f32 {
    if pts.is_empty() {
        return x;
    }
    let seg = |p0: [f32; 2], p1: [f32; 2], p2: [f32; 2], p3: [f32; 2]| -> f32 {
        let bz = |t: f32, i: usize| {
            let u = 1.0 - t;
            u * u * u * p0[i] + 3.0 * u * u * t * p1[i] + 3.0 * u * t * t * p2[i] + t * t * t * p3[i]
        };
        let (mut lo, mut hi) = (0.0f32, 1.0f32);
        for _ in 0..40 {
            let mid = 0.5 * (lo + hi);
            if bz(mid, 0) < x { lo = mid } else { hi = mid }
        }
        bz(0.5 * (lo + hi), 1)
    };
    let first = pts[0];
    if x <= first[0] {
        let s = [0.0, first[1]];
        return seg(s, s, [first[2], first[3]], [first[0], first[1]]);
    }
    for s in pts.windows(2) {
        let (a, b) = (s[0], s[1]);
        if x <= b[0] {
            // P0 = a.pos, P1 = a.right handle, P2 = b.left handle, P3 = b.pos
            return seg([a[0], a[1]], [a[4], a[5]], [b[2], b[3]], [b[0], b[1]]);
        }
    }
    let last = pts[pts.len() - 1];
    let e = [1.0, last[1]];
    seg([last[0], last[1]], [last[4], last[5]], e, e)
}

/// Taps of a box of half-width r: each integer offset weighs its pixel's overlap with [−r, r].
fn box_taps(r: f32) -> Vec<(i64, f32)> {
    if r <= 0.5 {
        return vec![(0, 1.0)];
    }
    let k = (r + 0.5).ceil() as i64;
    let mut taps = vec![];
    for t in -k..=k {
        let lo = (t as f32 - 0.5).max(-r);
        let hi = (t as f32 + 0.5).min(r);
        if hi > lo {
            taps.push((t, (hi - lo) / (2.0 * r)));
        }
    }
    taps
}

/// The blur's box taps as the reference GPU applies them, for an output pixel of the given parity
/// along the pass: texels are fetched in bilinear pairs whose fraction is rounded to 1/256
/// (scratch/fb/blurkern*.py, blurfit.py; impulse responses exact for r = 1.75 … 12 at even and odd
/// positions). Five taps (r < 2.5): pairs symmetric about the centre, (1, 2) and (−1, −2). Seven or
/// more: texture-aligned pairs (2m, 2m+1) — only an end pair holding a partial outer tap and a full
/// inner one changes, the left end for odd pixels and the right end for even ones (k odd).
fn blur_taps(r: f32, parity: i64) -> Vec<(i64, f32)> {
    let mut taps = box_taps(r);
    let k = taps.iter().map(|&(t, _)| t.abs()).max().unwrap_or(0);
    if k < 2 {
        return taps;
    }
    let get = |taps: &Vec<(i64, f32)>, t: i64| taps.iter().find(|&&(x, _)| x == t).map(|&(_, v)| v);
    let pair = |taps: &mut Vec<(i64, f32)>, first: i64, second: i64| {
        if let (Some(a), Some(b)) = (get(taps, first), get(taps, second)) {
            let s = a + b;
            let q = (b / s * 256.0).round() / 256.0;
            for e in taps.iter_mut() {
                if e.0 == first {
                    e.1 = s * (1.0 - q);
                } else if e.0 == second {
                    e.1 = s * q;
                }
            }
        }
    };
    if k == 2 {
        pair(&mut taps, 1, 2);
        pair(&mut taps, -1, -2);
    } else {
        // texel j + t is the first of its pair when j + t is even
        for t in -k..k {
            if (parity + t).rem_euclid(2) == 0 {
                pair(&mut taps, t, t + 1);
            }
        }
    }
    taps
}

/// The blur's fetches for an output pixel of the given parity: (offset in pixels, weight) — single
/// taps at integer offsets, and each pair of `blur_taps` as one bilinear fetch at its fractional
/// position (the same pairing and 1/256 fractions).
fn blur_fetches(r: f32, parity: i64) -> Vec<(f32, f32)> {
    let taps = box_taps(r);
    let k = taps.iter().map(|&(t, _)| t.abs()).max().unwrap_or(0);
    if k < 2 {
        return taps.iter().map(|&(t, w)| (t as f32, w)).collect();
    }
    let get = |t: i64| taps.iter().find(|&&(x, _)| x == t).map(|&(_, v)| v);
    let pairs: Vec<(i64, i64)> = if k == 2 { vec![(1, 2), (-1, -2)] } else { (-k..k).filter(|t| (parity + t).rem_euclid(2) == 0).map(|t| (t, t + 1)).collect() };
    let mut used = vec![];
    let mut out = vec![];
    for (a, b) in pairs {
        if let (Some(wa), Some(wb)) = (get(a), get(b)) {
            let s = wa + wb;
            let q = (wb / s * 256.0).round() / 256.0;
            out.push((a as f32 + q * (b - a) as f32, s));
            used.push(a);
            used.push(b);
        }
    }
    for &(t, w) in &taps {
        if !used.contains(&t) {
            out.push((t as f32, w));
        }
    }
    out
}

/// A separable pass whose taps depend on the parity of the output coordinate along `dir`.
fn box_pass_parity(src: &Image, even: &[(i64, f32)], odd: &[(i64, f32)], dir: (i64, i64), wrap: (bool, bool)) -> Image {
    use rayon::prelude::*;
    let (w, h) = (src.w, src.h);
    let color = src.color;
    // SAFETY: every pixel is written in `par_chunks_mut` below.
    let mut o = unsafe { Image::new_uninit(w, h, color) };
    o.px.par_chunks_mut(w.max(1)).enumerate().for_each(|(y_u, row)| {
        let y = y_u as i64;
        if dir == (1, 0) {
            let src_row = &src.px[y_u * w..(y_u + 1) * w];
            let pow2 = w.is_power_of_two();
            let mask = w.wrapping_sub(1);
            let wi = w as i64;
            for (x_u, dst) in row.iter_mut().enumerate() {
                let x = x_u as i64;
                let taps = if x_u & 1 == 0 { even } else { odd };
                if color {
                    let mut acc = [0.0f32; 4];
                    for &(t, wt) in taps {
                        let xi = x + t;
                        let sx = if wrap.0 {
                            if pow2 { (xi as usize) & mask } else { xi.rem_euclid(wi) as usize }
                        } else {
                            xi.clamp(0, wi - 1) as usize
                        };
                        let p = src_row[sx];
                        for c in 0..4 { acc[c] += p[c] * wt; }
                    }
                    *dst = acc;
                } else {
                    let mut acc = 0.0f32;
                    for &(t, wt) in taps {
                        let xi = x + t;
                        let sx = if wrap.0 {
                            if pow2 { (xi as usize) & mask } else { xi.rem_euclid(wi) as usize }
                        } else {
                            xi.clamp(0, wi - 1) as usize
                        };
                        acc += src_row[sx][0] * wt;
                    }
                    *dst = Image::gray(acc);
                }
            }
        } else if dir == (0, 1) {
            let taps = if y_u & 1 == 0 { even } else { odd };
            let pow2 = h.is_power_of_two();
            let mask = h.wrapping_sub(1);
            let hi = h as i64;
            let row_offs: Vec<(usize, f32)> = taps
                .iter()
                .map(|&(t, wt)| {
                    let yi = y + t;
                    let sy = if wrap.1 {
                        if pow2 { (yi as usize) & mask } else { yi.rem_euclid(hi) as usize }
                    } else {
                        yi.clamp(0, hi - 1) as usize
                    };
                    (sy * w, wt)
                })
                .collect();
            if color {
                for (x_u, dst) in row.iter_mut().enumerate() {
                    let mut acc = [0.0f32; 4];
                    for &(base, wt) in &row_offs {
                        let p = src.px[base + x_u];
                        for c in 0..4 { acc[c] += p[c] * wt; }
                    }
                    *dst = acc;
                }
            } else {
                for (x_u, dst) in row.iter_mut().enumerate() {
                    let mut acc = 0.0f32;
                    for &(base, wt) in &row_offs {
                        acc += src.px[base + x_u][0] * wt;
                    }
                    *dst = Image::gray(acc);
                }
            }
        } else {
            for (x_u, dst) in row.iter_mut().enumerate() {
                let x = x_u as i64;
                let taps = if (x * dir.0 + y * dir.1) % 2 == 0 { even } else { odd };
                let mut acc = [0.0f32; 4];
                for &(t, wt) in taps {
                    let p = src.fetch(x + t * dir.0, y + t * dir.1, wrap);
                    for c in 0..4 {
                        acc[c] += p[c] * wt;
                    }
                }
                *dst = acc;
            }
        }
    });
    o
}

/// A gradient map's 1024-texel unclamped f32 table (v8word, or a float node format): the v8+
/// Bézier table, or the gradient at i/1023 in f64 (shared by the CPU and GPU paths).
fn gradient_lut_f32(keys: &[(f32, [f32; 4])], has_v8w: bool, v8w: f32, smooth: bool) -> [[f32; 4]; 1024] {
    if has_v8w {
        build_v8_lut(keys, v8w)
    } else {
        std::array::from_fn(|i| lookup64(keys, i as f64 / 1023.0, smooth).map(|v| v as f32))
    }
}

/// A gradient map's nl-texel UNORM16 table (UNORM node formats without v8word): the gradient
/// at i/(nl - 1), rounded to 16-bit codes (shared by the CPU and GPU paths).
fn gradient_lut16(keys: &[(f32, [f32; 4])], v8w: f32, smooth: bool, nl: usize) -> Vec<[u32; 4]> {
    let denom = (nl - 1) as f64;
    (0..nl).map(|i| (if v8w != 0.0 { lookup_smooth(keys, i as f64 / denom, v8w as f64) } else { lookup64(keys, i as f64 / denom, smooth) })
        .map(|v| (((v as f32) * 65535.0).clamp(0.0, 65535.0) as f64 + 0.5).floor() as u32)).collect()
}

/// Build the exact 1024-texel unclamped f32 LUT for v8+ gradient maps with `v8word` (byte3 bit 1),
/// verified to ≤ 1 f32 ULP across 55 full/zoom probes and edge cases on sbsrender 14.1 vk
/// (cx/gmv8_2/REPORT.md). Keys must already be sorted by position.
fn build_v8_lut(sorted_keys: &[(f32, [f32; 4])], w: f32) -> [[f32; 4]; 1024] {
    const STEP: f32 = 1.0 / 1023.0;
    const EPS: f32 = 0.5 * STEP;

    #[inline]
    fn mix(a: f32, b: f32, t: f32) -> f32 {
        a * (1.0 - t) + b * t
    }
    #[inline]
    fn cubic(p: [f32; 4], t: f32) -> f32 {
        let a = mix(p[0], p[1], t);
        let b = mix(p[1], p[2], t);
        let c = mix(p[2], p[3], t);
        mix(mix(a, b, t), mix(b, c, t), t)
    }
    #[inline]
    fn derivative(p: [f32; 4], t: f32) -> f32 {
        let a = 3.0 * (p[1] - p[0]);
        let b = 3.0 * (p[2] - p[1]);
        let c = 3.0 * (p[3] - p[2]);
        mix(mix(a, b, t), mix(b, c, t), t)
    }
    fn invert(p: [f32; 4], x: f32, mut t: f32) -> f32 {
        let (mut lo, mut hi) = (0.0f32, 1.0f32);
        for outer in 0..32 {
            let guess = t;
            for _ in 0..100 {
                let err = cubic(p, t) - x;
                if err.abs() < EPS {
                    return t;
                }
                let d = derivative(p, t);
                if d.abs() < 1.0e-4 {
                    break;
                }
                t -= err / d;
                if !t.is_finite() {
                    break;
                }
            }
            t = guess;
            if outer != 0 && cubic(p, hi) - cubic(p, lo) < EPS {
                return t;
            }
            if cubic(p, t) < x {
                lo = t;
            } else {
                hi = t;
            }
            t = (lo + hi) * 0.5;
        }
        t
    }

    if sorted_keys.is_empty() {
        return [[0.0, 0.0, 0.0, 1.0]; 1024];
    }
    if sorted_keys.len() == 1 {
        return [sorted_keys[0].1; 1024];
    }
    let first = sorted_keys[0];
    let last = sorted_keys[sorted_keys.len() - 1];
    let mut keys = Vec::with_capacity(sorted_keys.len() + 2);
    if first.0 > 0.0 {
        keys.push((0.0, first.1));
    }
    keys.extend_from_slice(sorted_keys);
    if last.0 < 1.0 {
        keys.push((1.0, last.1));
    }
    let n = keys.len();
    let mut left = keys.clone();
    let mut right = keys.clone();
    if n > 2 {
        for j in 1..n - 1 {
            let span = keys[j + 1].0 - keys[j - 1].0;
            let dl = w * (keys[j].0 - keys[j - 1].0) * 0.5;
            let dr = w * (keys[j + 1].0 - keys[j].0) * 0.5;
            left[j].0 -= dl;
            right[j].0 += dr;
            for c in 0..4 {
                let slope = if span != 0.0 { (keys[j + 1].1[c] - keys[j - 1].1[c]) / span } else { 0.0 };
                left[j].1[c] -= dl * slope;
                right[j].1[c] += dr * slope;
            }
        }
        right[0].0 = keys[0].0 + (left[1].0 - keys[0].0) * w * 0.5;
        left[n - 1].0 = keys[n - 1].0 + (right[n - 2].0 - keys[n - 1].0) * w * 0.5;
        for c in 0..4 {
            right[0].1[c] = keys[0].1[c] + (left[1].1[c] - keys[0].1[c]) * w * 0.5;
            left[n - 1].1[c] = keys[n - 1].1[c] + (right[n - 2].1[c] - keys[n - 1].1[c]) * w * 0.5;
        }
    }
    let (mut j, mut t) = (0usize, 0.5f32);
    std::array::from_fn(|i| {
        let x = i as f32 * STEP;
        if j < n - 2 && x > keys[j + 1].0 + EPS {
            j += 1;
            t = 0.5;
        }
        let (a, b) = (keys[j], keys[j + 1]);
        if (x - a.0).abs() <= EPS {
            return a.1;
        }
        if (x - b.0).abs() <= EPS {
            return b.1;
        }
        if x <= first.0 {
            return first.1;
        }
        if x >= last.0 {
            return last.1;
        }
        if w == 0.0 || n == 2 || a.0 == b.0 {
            return std::array::from_fn(|c| a.1[c] + (x - a.0) * ((b.1[c] - a.1[c]) / (b.0 - a.0)));
        }
        let px = [a.0, right[j].0, left[j + 1].0, b.0];
        t = invert(px, x, t);
        std::array::from_fn(|c| cubic([a.1[c], right[j].1[c], left[j + 1].1[c], b.1[c]], t))
    })
}

/// Sample a 1024-texel f32 LUT with GPU texture-unit 1/256 fractional weights.
fn sample_f32_lut(lut: &[[f32; 4]; 1024], x: f32, repeat: bool) -> [f32; 4] {
    let x = if x.is_finite() { x } else { 0.0 };
    let coord = if repeat {
        x.mul_add(1023.0 / 1024.0, 0.5 / 1024.0).rem_euclid(1.0)
    } else {
        x.clamp(0.0, 1.0).mul_add(1023.0 / 1024.0, 0.5 / 1024.0)
    };
    let u = coord * 1024.0 - 0.5;
    let i = u.floor() as i32;
    let wt = ((u - i as f32) * 256.0 + 0.5).floor() / 256.0;
    let index = |v: i32| if repeat { v.rem_euclid(1024) as usize } else { v.clamp(0, 1023) as usize };
    let (p0, p1) = (lut[index(i)], lut[index(i + 1)]);
    if wt <= 0.0 {
        return p0;
    }
    if wt >= 1.0 {
        return p1;
    }
    let wf = wt as f64;
    std::array::from_fn(|c| (p0[c] as f64 * (1.0 - wf) + p1[c] as f64 * wf) as f32)
}


/// v8+ "smooth" gradient (direct f64 fallback for
fn lookup_smooth(keys: &[(f32, [f32; 4])], x: f64, w: f64) -> [f64; 4] {
    let n = keys.len();
    if n == 0 { return [0.0, 0.0, 0.0, 1.0]; }
    let kx: Vec<f64> = keys.iter().map(|k| k.0 as f64).collect();
    let ky: Vec<[f64; 4]> = keys.iter().map(|k| k.1.map(|v| v as f64)).collect();
    if n == 1 || x <= kx[0] { return ky[0]; }
    if x >= kx[n - 1] { return ky[n - 1]; }
    // handles: (x, y[4]) left and right of each key
    let mut hl: Vec<(f64, [f64; 4])> = (0..n).map(|i| (kx[i], ky[i])).collect();
    let mut hr = hl.clone();
    for i in 1..n - 1 {
        let span = kx[i + 1] - kx[i - 1];
        let slope: [f64; 4] = std::array::from_fn(|c| if span > 0.0 { (ky[i + 1][c] - ky[i - 1][c]) / span } else { 0.0 });
        let dl = w * (kx[i] - kx[i - 1]) / 2.0;
        let dr = w * (kx[i + 1] - kx[i]) / 2.0;
        hl[i] = (kx[i] - dl, std::array::from_fn(|c| ky[i][c] - dl * slope[c]));
        hr[i] = (kx[i] + dr, std::array::from_fn(|c| ky[i][c] + dr * slope[c]));
    }
    if n == 2 {
        for c in [0usize, 1] { let _ = c; }
        hr[0] = (kx[0] + (kx[1] - kx[0]) / 3.0, std::array::from_fn(|c| ky[0][c] + (ky[1][c] - ky[0][c]) / 3.0));
        hl[1] = (kx[1] - (kx[1] - kx[0]) / 3.0, std::array::from_fn(|c| ky[1][c] - (ky[1][c] - ky[0][c]) / 3.0));
    } else {
        let f = w / 2.0;
        let a = hl[1];
        hr[0] = (kx[0] + (a.0 - kx[0]) * f, std::array::from_fn(|c| ky[0][c] + (a.1[c] - ky[0][c]) * f));
        let b = hr[n - 2];
        hl[n - 1] = (kx[n - 1] + (b.0 - kx[n - 1]) * f, std::array::from_fn(|c| ky[n - 1][c] + (b.1[c] - ky[n - 1][c]) * f));
    }
    let bez = |p0: f64, p1: f64, p2: f64, p3: f64, s: f64| (1.0 - s).powi(3) * p0 + 3.0 * (1.0 - s).powi(2) * s * p1 + 3.0 * (1.0 - s) * s * s * p2 + s.powi(3) * p3;
    for i in 0..n - 1 {
        if x <= kx[i + 1] {
            let (x0, x1, x2, x3) = (kx[i], hr[i].0, hl[i + 1].0, kx[i + 1]);
            let (mut lo, mut hi) = (0.0f64, 1.0f64);
            for _ in 0..60 {
                let m = 0.5 * (lo + hi);
                if bez(x0, x1, x2, x3, m) < x { lo = m } else { hi = m }
            }
            let s = 0.5 * (lo + hi);
            return std::array::from_fn(|c| bez(ky[i][c], hr[i].1[c], hl[i + 1].1[c], ky[i + 1][c], s));
        }
    }
    ky[n - 1]
}

/// The gradient in f64 (key positions and colors as stored).
fn lookup64(keys: &[(f32, [f32; 4])], x: f64, smooth: bool) -> [f64; 4] {
    if keys.is_empty() {
        return [0.0, 0.0, 0.0, 1.0];
    }
    let c64 = |c: [f32; 4]| c.map(|v| v as f64);
    if x <= keys[0].0 as f64 {
        return c64(keys[0].1);
    }
    for w in keys.windows(2) {
        let ((p0, c0), (p1, c1)) = ((w[0].0 as f64, c64(w[0].1)), (w[1].0 as f64, c64(w[1].1)));
        if x <= p1 {
            let mut t = if p1 > p0 { (x - p0) / (p1 - p0) } else { 1.0 };
            if smooth {
                t = t * t * (3.0 - 2.0 * t);
            }
            return std::array::from_fn(|k| c0[k] + (c1[k] - c0[k]) * t);
        }
    }
    c64(keys[keys.len() - 1].1)
}

fn rgb_to_hsl(r: f32, g: f32, b: f32) -> (f32, f32, f32) {
    let mx = r.max(g).max(b);
    let mn = r.min(g).min(b);
    let l = (mx + mn) / 2.0;
    if mx == mn {
        return (0.0, 0.0, l);
    }
    let d = mx - mn;
    // Matches the GPU RGBtoHCV/RGBtoHSL family: both normalisations retain
    // the same epsilon.  The sector offsets below are measured from 32F
    // black-box probes; they account for the particular branchless ordering
    // used by Substance at and around its hue-sector boundaries.
    const E: f32 = 1.0 / 4096.0;
    let s = d / (1.0 - (2.0 * l - 1.0).abs() + E);
    let raw = if mx == r {
        (g - b) + if g < b { 6.0 * d } else { 0.0 }
    } else if mx == g {
        (b - r) + 2.0 * d
    } else {
        (r - g) + 4.0 * d
    };
    let bias = if raw == 0.0 {
        -4.0 * E
    } else if raw < 2.0 * d {
        -2.0 * E
    } else if raw <= 4.0 * d {
        0.0
    } else {
        2.0 * E
    };
    (((raw + bias) / (6.0 * (d + E))).rem_euclid(1.0), s, l)
}

fn hsl_to_rgb(h: f32, s: f32, l: f32) -> (f32, f32, f32) {
    if s == 0.0 {
        return (l, l, l);
    }
    let q = if l < 0.5 { l * (1.0 + s) } else { l + s - l * s };
    let p = 2.0 * l - q;
    let f = |mut t: f32| {
        t = t.rem_euclid(1.0);
        if t < 1.0 / 6.0 {
            p + (q - p) * 6.0 * t
        } else if t < 0.5 {
            q
        } else if t < 2.0 / 3.0 {
            p + (q - p) * (2.0 / 3.0 - t) * 6.0
        } else {
            p
        }
    };
    (f(h + 1.0 / 3.0), f(h), f(h - 1.0 / 3.0))
}

/// A caller-supplied image input as the graph-input node (`color`, format `fmt`, w x h) sees it:
/// a gray node reads a color file as the mean of R, G, B (a one-channel file as it is), the alpha
/// is the file's (1 without one); a half-float node stores the values rounded toward zero.
fn input_image(src: &Image, sfmt: u32, color: bool, fmt: u32, w: usize, h: usize) -> Image {
    use rayon::prelude::*;
    let third = 1.0f32 / 3.0;
    // a gray node of a colour file resizes the colour image first and takes the mean after
    let late_gray = !color && src.color;
    // SAFETY: every pixel is written in `par_iter_mut` below.
    let mut img = unsafe { Image::new_uninit(src.w, src.h, color || late_gray) };
    img.px.par_iter_mut().zip(&src.px).for_each(|(q, p)| {
        let mut v = if color || late_gray {
            *p
        } else if !src.color {
            Image::gray(p[0])
        } else {
            // a dot product with 1/3: G times it, then R and B fused multiply-adds
            Image::gray(p[2].mul_add(third, p[0].mul_add(third, p[1] * third)))
        };
        if fmt == 2 && !late_gray {
            v = v.map(crate::image::half_trunc);
        }
        *q = v;
    });
    let mut out = input_resize(img, sfmt, fmt, w, h);
    if late_gray {
        // SAFETY: every pixel is written in `par_iter_mut` below.
        let mut g = unsafe { Image::new_uninit(out.w, out.h, false) };
        g.px.par_iter_mut().zip(&out.px).for_each(|(q, p)| {
            let v = p[2].mul_add(third, p[0].mul_add(third, p[1] * third));
            let mut px = Image::gray(v);
            if fmt == 2 { px = px.map(crate::image::half_trunc); }
            *q = px;
        });
        out = g;
    }
    out
}

fn input_resize(img: Image, sfmt: u32, fmt: u32, w: usize, h: usize) -> Image {
    use rayon::prelude::*;
    if (img.w, img.h) == (w, h) {
        return img;
    }
    // Per axis the file is first resampled to s1 = the node size times a power of two nearest
    // to the file's size (the largest not above it when downsizing, the smallest not below it
    // when upsizing): a bilinear at the new pixel centres from the file held in a power-of-two
    // texture (zero fill, clamped edges). The resize chain below continues from s1.
    let pick = |len: usize, node: usize| -> usize {
        let mut s1 = node;
        if len >= node {
            while s1 * 2 <= len { s1 *= 2; }
        } else {
            while s1 / 2 >= len { s1 /= 2; }
        }
        s1
    };
    let (s1x, s1y) = (pick(img.w, w), pick(img.h, h));
    let resampled = (s1x, s1y) != (img.w, img.h);
    let img = if !resampled {
        img
    } else {
        let (pw, ph) = (img.w.next_power_of_two(), img.h.next_power_of_two());
        let mut pad = Image::new(pw, ph, img.color, [0.0; 4]);
        pad.px.par_chunks_mut(pw).take(img.h).enumerate().for_each(|(y, row)| {
            row[..img.w].copy_from_slice(&img.px[y * img.w..(y + 1) * img.w]);
        });
        let (fx, fy) = (img.w as f32 / s1x as f32, img.h as f32 / s1y as f32);
        // SAFETY: every pixel is written in `par_chunks_mut` below.
        let mut o = unsafe { Image::new_uninit(s1x, s1y, img.color) };
        o.px.par_chunks_mut(s1x).enumerate().for_each(|(y, row)| {
            let v = (y as f32 + 0.5) * fy / ph as f32;
            for (x, px) in row.iter_mut().enumerate() {
                *px = pad.bilinear_or((x as f32 + 0.5) * fx / pw as f32, v, (false, false), None, sfmt);
            }
        });
        o.quantize(fmt);
        o
    };
    if (img.w, img.h) == (w, h) {
        return img;
    }
    // another size: the identity transformation's resize chain (per axis halvings by pair
    // averages stored in the node's format, then per axis 2x bilinear upsamples)
    let wrap = false;
    let upf = sfmt;
    let mut cur = img;
    let mut sample_fmt = if resampled { 3 } else { sfmt };
    let mut halved = false;
    while cur.w > w || cur.h > h {
        halved = true;
        if sample_fmt <= 1 && fmt >= 2 {
            // UNORM file, float node: the first halving averages the 16-bit codes (ties up)
            let (ax, ay) = (cur.w > w, cur.h > h);
            let (nx, ny) = (1 + ax as usize, 1 + ay as usize);
            let (ow, oh) = (cur.w / nx, cur.h / ny);
            // SAFETY: every pixel is written in `par_chunks_mut` below.
            let mut o = unsafe { Image::new_uninit(ow, oh, cur.color) };
            let n = (nx * ny) as u32;
            o.px.par_chunks_mut(ow).enumerate().for_each(|(y, row)| {
                for (x, dst) in row.iter_mut().enumerate() {
                    let mut sum = [0u32; 4];
                    for dy in 0..ny { for dx in 0..nx {
                        let p = cur.at(x * nx + dx, y * ny + dy);
                        for c in 0..4 { sum[c] += (p[c].clamp(0.0, 1.0) * 65535.0).round() as u32; }
                    } }
                    *dst = sum.map(|t| ((t + n / 2) / n) as f32 / 65535.0);
                }
            });
            o.quantize(fmt);
            cur = o;
        } else {
            cur = cur.downsample_axes_sampled(cur.w > w, cur.h > h, fmt, sample_fmt);
        }
        sample_fmt = fmt;
    }
    // the first upsample reads the file's own texture (UNORM codes interpolated as integers);
    // the following ones read the float intermediates
    let upq = true;
    let mut first = !resampled && !halved;
    while cur.w < w || cur.h < h {
        cur = cur.upsample_axes_fmt(cur.w < w, cur.h < h, (wrap, wrap), if first { upf } else { 3 });
        if upq { cur.quantize(fmt); }
        first = false;
    }
    cur
}

fn from_jpeg(d: &crate::jpeg::Decoded, color: bool) -> Image {
    use rayon::prelude::*;
    // SAFETY: every pixel is written in `par_iter_mut` below.
    let mut img = unsafe { Image::new_uninit(d.w, d.h, color) };
    let unit = |v: u8| f32::from(v) / 255.0;
    img.px.par_iter_mut().zip(d.px.par_chunks_exact(d.ch)).for_each(|(to, p)| {
        *to = if !color || d.ch == 1 {
            let g = unit(p[0]);
            if color { [g, g, g, 1.0] } else { Image::gray(g) }
        } else {
            [unit(p[0]), unit(p[1]), unit(p[2]), 1.0]
        };
    });
    img
}

pub fn f16_to_f32(h: u16) -> f32 {
    let s = ((h >> 15) & 1) as u32;
    let e = ((h >> 10) & 0x1F) as i32;
    let m = (h & 0x3FF) as u32;
    let v = if e == 0 {
        (m as f32) * 2f32.powi(-24)
    } else if e == 31 {
        if m == 0 { f32::INFINITY } else { f32::NAN }
    } else {
        f32::from_bits(((e - 15 + 127) as u32) << 23 | m << 13)
    };
    if s == 1 { -v } else { v }
}
