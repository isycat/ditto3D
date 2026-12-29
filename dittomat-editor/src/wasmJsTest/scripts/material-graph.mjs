import { materialGraphs } from "../../wasmJsMain/resources/material-graph.mjs";
import { withAllocation } from "../../../../ditto3d-core/src/wasmJsMain/resources/scene-files.mjs";

const SIZE = 64;
const UNIFORM = 0, NOISE = 1, NORMAL = 40, FUNCTION = 50, MESH_MAP = 52;

function check(test, why) { if (!test) throw Error(why); }

const {instance} = await WebAssembly.instantiate(readbuffer(arguments[0]));
const graphs = materialGraphs(instance.exports, withAllocation);

/** Each node is [kind, inputs, parameters]. */
function evaluate(nodes, outputs, programs = [], maps = []) {
    const pad = (values, length, fill) => [...values, ...Array(length - values.length).fill(fill)];
    const ints = Int32Array.from(nodes.flatMap(([kind, inputs]) => [kind, ...pad(inputs, 5, -1)]));
    const floats = Float32Array.from([...nodes.flatMap(([, , parameters]) => pad(parameters, 12, 0)), ...programs]);
    return graphs.evaluate(SIZE, nodes.length, ints, floats, Int32Array.from(pad(outputs, 7, -1)), maps);
}

const white = image => image.every(pixel => pixel === -1);

// a * 4, from an input of 0.5
const program = [0, 1, 3, 0, 0, 2, 4, 6];
const scaled = evaluate([[UNIFORM, [], [0.5, 0.5, 0.5, 1]], [FUNCTION, [0], [0, program.length]]], [1], program);
check(white(scaled[0]), "function node");
check(scaled[3] === null, "no normal map without a normal output");

const bumpy = evaluate([[NOISE, [], [4, 1]], [NORMAL, [0], [3]]], [0, -1, -1, 0, 1]);
check(new Set(bumpy[0]).size > 20 && new Set(bumpy[3]).size > 20, "noise and its normal map");

const rgba = new Float32Array(2 * 2 * 4).fill(1);
const mapped = evaluate([[MESH_MAP, [], [1]]], [0], [], [{kind: 1, width: 2, height: 2, rgba}]);
check(white(mapped[0]), "mesh map");
check(!white(evaluate([[MESH_MAP, [], [1]]], [0])[0]), "a missing mesh map");
check(evaluate([], [])[0].length === SIZE * SIZE, "an empty graph");
