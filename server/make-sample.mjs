#!/usr/bin/env node
// Generate a minimal valid 1m cube as samples/cube.glb (glTF 2.0 binary).
// Usage: node make-sample.mjs [output.glb]

import { mkdir, writeFile } from 'node:fs/promises';
import path from 'node:path';

const out = path.resolve(process.argv[2] || 'samples/cube.glb');
const H = 0.5; // half-size -> 1m cube

// 6 faces x 4 vertices, outward-facing CCW winding
const FACES = [
  { n: [0, 0, 1], v: [[-H, -H, H], [H, -H, H], [H, H, H], [-H, H, H]] },   // +Z
  { n: [0, 0, -1], v: [[-H, -H, -H], [-H, H, -H], [H, H, -H], [H, -H, -H]] }, // -Z
  { n: [1, 0, 0], v: [[H, -H, H], [H, -H, -H], [H, H, -H], [H, H, H]] },   // +X
  { n: [-1, 0, 0], v: [[-H, -H, -H], [-H, -H, H], [-H, H, H], [-H, H, -H]] }, // -X
  { n: [0, 1, 0], v: [[-H, H, H], [H, H, H], [H, H, -H], [-H, H, -H]] },   // +Y
  { n: [0, -1, 0], v: [[-H, -H, -H], [H, -H, -H], [H, -H, H], [-H, -H, H]] }, // -Y
];

const positions = [];
const normals = [];
const indices = [];
for (const face of FACES) {
  const base = positions.length / 3;
  for (const v of face.v) {
    positions.push(...v);
    normals.push(...face.n);
  }
  indices.push(base, base + 1, base + 2, base, base + 2, base + 3);
}

const posBytes = Buffer.alloc(positions.length * 4);
positions.forEach((f, i) => posBytes.writeFloatLE(f, i * 4));
const nrmBytes = Buffer.alloc(normals.length * 4);
normals.forEach((f, i) => nrmBytes.writeFloatLE(f, i * 4));
const idxBytes = Buffer.alloc(indices.length * 2);
indices.forEach((i, j) => idxBytes.writeUInt16LE(i, j * 2));

const bin = Buffer.concat([posBytes, nrmBytes, idxBytes]);
const posOffset = 0;
const nrmOffset = posBytes.length;
const idxOffset = posBytes.length + nrmBytes.length;

const gltf = {
  asset: { version: '2.0', generator: 'make-sample.mjs' },
  scene: 0,
  scenes: [{ nodes: [0] }],
  nodes: [{ mesh: 0, name: 'Cube' }],
  meshes: [{
    name: 'Cube',
    primitives: [{
      attributes: { POSITION: 0, NORMAL: 1 },
      indices: 2,
      material: 0,
    }],
  }],
  materials: [{
    name: 'SampleRed',
    pbrMetallicRoughness: {
      baseColorFactor: [0.8, 0.25, 0.25, 1.0],
      metallicFactor: 0.0,
      roughnessFactor: 0.8,
    },
  }],
  buffers: [{ byteLength: bin.length }],
  bufferViews: [
    { buffer: 0, byteOffset: posOffset, byteLength: posBytes.length, target: 34962 },
    { buffer: 0, byteOffset: nrmOffset, byteLength: nrmBytes.length, target: 34962 },
    { buffer: 0, byteOffset: idxOffset, byteLength: idxBytes.length, target: 34963 },
  ],
  accessors: [
    { bufferView: 0, componentType: 5126, count: positions.length / 3, type: 'VEC3', min: [-H, -H, -H], max: [H, H, H] },
    { bufferView: 1, componentType: 5126, count: normals.length / 3, type: 'VEC3' },
    { bufferView: 2, componentType: 5123, count: indices.length, type: 'SCALAR' },
  ],
};

let json = Buffer.from(JSON.stringify(gltf), 'utf8');
const jsonPad = (4 - (json.length % 4)) % 4;
if (jsonPad) json = Buffer.concat([json, Buffer.alloc(jsonPad, 0x20)]);
const binPad = (4 - (bin.length % 4)) % 4;
const binPadded = binPad ? Buffer.concat([bin, Buffer.alloc(binPad)]) : bin;

const total = 12 + 8 + json.length + 8 + binPadded.length;
const glb = Buffer.alloc(total);
let o = 0;
glb.writeUInt32LE(0x46546c67, o); o += 4; // 'glTF'
glb.writeUInt32LE(2, o); o += 4;
glb.writeUInt32LE(total, o); o += 4;
glb.writeUInt32LE(json.length, o); o += 4;
glb.writeUInt32LE(0x4e4f534a, o); o += 4; // 'JSON'
json.copy(glb, o); o += json.length;
glb.writeUInt32LE(binPadded.length, o); o += 4;
glb.writeUInt32LE(0x004e4942, o); o += 4; // 'BIN'
binPadded.copy(glb, o);

await mkdir(path.dirname(out), { recursive: true });
await writeFile(out, glb);
console.log(`Wrote ${out} (${glb.length} bytes)`);
