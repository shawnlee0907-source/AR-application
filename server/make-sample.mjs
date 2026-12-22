// Generates a tiny 20cm cube GLB for testing the catalog + AR flow.
// Usage: node make-sample.mjs [output path]
import { writeFile, mkdir } from 'node:fs/promises';
import { dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const output = process.argv[2] || fileURLToPath(new URL('./samples/cube.glb', import.meta.url));
const s = 0.1;

const faces = [
  { n: [0, 0, 1], v: [[-s, -s, s], [s, -s, s], [s, s, s], [-s, -s, s], [s, s, s], [-s, s, s]] },
  { n: [0, 0, -1], v: [[s, -s, -s], [-s, -s, -s], [-s, s, -s], [s, -s, -s], [-s, s, -s], [s, s, -s]] },
  { n: [1, 0, 0], v: [[s, -s, s], [s, -s, -s], [s, s, -s], [s, -s, s], [s, s, -s], [s, s, s]] },
  { n: [-1, 0, 0], v: [[-s, -s, -s], [-s, -s, s], [-s, s, s], [-s, -s, -s], [-s, s, s], [-s, s, -s]] },
  { n: [0, 1, 0], v: [[-s, s, s], [s, s, s], [s, s, -s], [-s, s, s], [s, s, -s], [-s, s, -s]] },
  { n: [0, -1, 0], v: [[-s, -s, -s], [s, -s, -s], [s, -s, s], [-s, -s, -s], [s, -s, s], [-s, -s, s]] }
];

const positions = [];
const normals = [];
const indices = [];
for (let f = 0; f < faces.length; f++) {
  for (const v of faces[f].v) positions.push(...v);
  for (let i = 0; i < 6; i++) normals.push(...faces[f].n);
  for (let i = 0; i < 6; i++) indices.push(f * 6 + i);
}

const positionBytes = Buffer.alloc(positions.length * 4);
positions.forEach((value, i) => positionBytes.writeFloatLE(value, i * 4));
const normalBytes = Buffer.alloc(normals.length * 4);
normals.forEach((value, i) => normalBytes.writeFloatLE(value, i * 4));
const indexBytes = Buffer.alloc(indices.length * 2);
indices.forEach((value, i) => indexBytes.writeUInt16LE(value, i * 2));

const pad4 = (buffer, byte) => {
  const remainder = buffer.length % 4;
  return remainder === 0 ? buffer : Buffer.concat([buffer, Buffer.alloc(4 - remainder, byte)]);
};

const bin = Buffer.concat([positionBytes, normalBytes, pad4(indexBytes, 0)]);
const positionLength = positionBytes.length;
const normalLength = normalBytes.length;

const json = {
  asset: { version: '2.0', generator: 'ARModelPlacement make-sample.mjs' },
  scene: 0,
  scenes: [{ nodes: [0] }],
  nodes: [{ mesh: 0 }],
  meshes: [{
    primitives: [{ attributes: { POSITION: 0, NORMAL: 1 }, indices: 2, material: 0 }]
  }],
  materials: [{ pbrMetallicRoughness: { baseColorFactor: [0.25, 0.65, 0.95, 1] } }],
  bufferViews: [
    { buffer: 0, byteOffset: 0, byteLength: positionLength },
    { buffer: 0, byteOffset: positionLength, byteLength: normalLength },
    { buffer: 0, byteOffset: positionLength + normalLength, byteLength: indexBytes.length }
  ],
  accessors: [
    { bufferView: 0, componentType: 5126, count: positions.length / 3, type: 'VEC3', min: [-s, -s, -s], max: [s, s, s] },
    { bufferView: 1, componentType: 5126, count: normals.length / 3, type: 'VEC3' },
    { bufferView: 2, componentType: 5123, count: indices.length, type: 'SCALAR' }
  ],
  buffers: [{ byteLength: bin.length }]
};

const jsonBytes = pad4(Buffer.from(JSON.stringify(json), 'utf8'), 0x20);
const header = Buffer.alloc(12);
header.writeUInt32LE(0x46546C67, 0);
header.writeUInt32LE(2, 4);
header.writeUInt32LE(12 + 8 + jsonBytes.length + 8 + bin.length, 8);

const jsonHeader = Buffer.alloc(8);
jsonHeader.writeUInt32LE(jsonBytes.length, 0);
jsonHeader.writeUInt32LE(0x4E4F534A, 4);

const binHeader = Buffer.alloc(8);
binHeader.writeUInt32LE(bin.length, 0);
binHeader.writeUInt32LE(0x004E4942, 4);

await mkdir(dirname(output), { recursive: true });
await writeFile(output, Buffer.concat([header, jsonHeader, jsonBytes, binHeader, bin]));
console.log(`Wrote ${output} (${header.readUInt32LE(8)} bytes)`);
