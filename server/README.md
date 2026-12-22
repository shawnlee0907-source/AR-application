# AR Model Catalog API

Small Express API that stores 3D model files in MongoDB GridFS and returns their metadata
so an Android AR app can list, preview and download models.

## Running

```bash
cd server
npm install
cp .env.example .env      # edit MONGODB_URI / PUBLIC_BASE_URL
npm start
```

`MONGODB_URI` defaults to `mongodb://127.0.0.1:27017` and the database to `ar_model_catalog`.
No schema setup is required; the database and collections are created on first use.

Set `PUBLIC_BASE_URL` to `http://<your-computer-LAN-IP>:3000` when testing on a phone.
`localhost` will not work from the phone — the app builds file URLs from this value.
The API must allow port 3000 through the Windows firewall.

## Endpoints

| Method | Path | Description |
| --- | --- | --- |
| GET | `/api/health` | Liveness check |
| GET | `/api/models` | List all models (newest first) |
| GET | `/api/models/:id` | Get one model's metadata |
| GET | `/api/models/:id/file` | Download the GLB/GLTF/OBJ file (supports Range) |
| GET | `/api/models/:id/thumbnail` | Download the thumbnail image |
| POST | `/api/models` | Upload a model (multipart, see below) |
| DELETE | `/api/models/:id` | Delete model, file and thumbnail |

`POST /api/models` accepts multipart fields:

- `model` (required) — `.glb`, `.gltf` or `.obj` file
- `name` (required) — display name
- `description` (optional)
- `thumbnail` (optional) — PNG/JPEG/WebP image

Helper scripts (Node 18+ built-ins only, no extra dependencies):

- `node make-sample.mjs` — generates `samples/cube.glb`, a 20 cm test cube.
- `node seed.mjs <file.glb> [name] [base url]` — uploads a local file to the catalog.

This API has no authentication. It is intended for a local/dev environment; add auth before
exposing it to the internet.
