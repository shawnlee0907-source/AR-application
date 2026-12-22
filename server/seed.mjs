// Upload a local model to the catalog. Uses only Node built-ins (Node 18+).
// Usage: node seed.mjs <path/to/model.glb> [display name] [api base url]
import { readFile } from 'node:fs/promises';
import { basename, extname } from 'node:path';

const [filePath, displayName, baseUrl = 'http://127.0.0.1:3000'] = process.argv.slice(2);

if (!filePath) {
  console.error('Usage: node seed.mjs <path/to/model.glb> [display name] [api base url]');
  process.exit(1);
}

const bytes = await readFile(filePath);
const fileName = basename(filePath);
const form = new FormData();
form.append('name', displayName || basename(filePath, extname(filePath)));
form.append('description', 'Uploaded via seed.mjs');
form.append('model', new Blob([bytes], { type: 'application/octet-stream' }), fileName);

const response = await fetch(`${baseUrl}/api/models`, { method: 'POST', body: form });
const body = await response.text();

if (!response.ok) {
  console.error(`Upload failed (${response.status}): ${body}`);
  process.exit(1);
}

console.log(`Uploaded: ${body}`);
