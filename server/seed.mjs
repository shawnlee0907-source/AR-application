#!/usr/bin/env node
// Upload a local .glb/.gltf/.obj file to the catalog API.
// Usage: node seed.mjs <file> "<name>" [baseUrl] [description]
// Auth: set MERCHANT_USERNAME / MERCHANT_PASSWORD env vars when the API has auth enabled.

import { readFile } from 'node:fs/promises';
import path from 'node:path';

const [fileArg, name, baseUrl = 'http://127.0.0.1:3000', description = ''] = process.argv.slice(2);
if (!fileArg || !name) {
  console.error('Usage: node seed.mjs <file> "<name>" [baseUrl] [description]');
  process.exit(1);
}

const filePath = path.resolve(fileArg);
const buffer = await readFile(filePath);
const ext = path.extname(filePath).slice(1).toLowerCase();

let token = null;
const { MERCHANT_USERNAME, MERCHANT_PASSWORD } = process.env;
if (MERCHANT_USERNAME && MERCHANT_PASSWORD) {
  const login = await fetch(`${baseUrl}/api/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: MERCHANT_USERNAME, password: MERCHANT_PASSWORD }),
  });
  if (!login.ok) {
    console.error(`Login failed: ${login.status} ${await login.text()}`);
    process.exit(1);
  }
  token = (await login.json()).token;
}

const form = new FormData();
form.append('file', new Blob([buffer]), path.basename(filePath));
form.append('name', name);
form.append('description', description);
form.append('format', ext);

const res = await fetch(`${baseUrl}/api/models`, {
  method: 'POST',
  headers: token ? { Authorization: `Bearer ${token}` } : {},
  body: form,
});

const body = await res.json().catch(() => ({}));
if (!res.ok) {
  console.error(`Upload failed: ${res.status}`, body);
  process.exit(1);
}
console.log(`Uploaded "${body.name}" -> ${body.id}`);
console.log(`file: ${body.fileUrl}`);
