# ARModelPlacement

Native Android (Kotlin + ARCore) app that lets you pick a 3D model from a catalog stored in
MongoDB, then place it on a detected surface in AR.

## Architecture

```
Android app  --HTTP-->  Express REST API  --driver-->  MongoDB
   |                          |                        |
   | catalog grid             | /api/models            | models (metadata)
   | upload flow              | GridFS download        | model_files (binary)
   | GLB renderer             |                        |
```

The app never talks to MongoDB directly. Model binaries live in GridFS, metadata (name,
description, thumbnail reference, file id) lives in a `models` collection.

## Setup

### 1. MongoDB

Use a local `mongod` on port 27017, or any MongoDB Atlas URI. No schema setup is needed —
collections are created on first use.

### 2. API

```bash
cd server
npm install
cp .env.example .env
# edit .env: MONGODB_URI, and PUBLIC_BASE_URL = http://<your-LAN-IP>:3000
npm start
```

Health check: `http://<your-LAN-IP>:3000/api/health`.

Upload a model from the command line:

```bash
node seed.mjs chair.glb "Office chair" http://127.0.0.1:3000
```

A ready-made test cube is included:

```bash
node make-sample.mjs                 # writes samples/cube.glb
node seed.mjs samples/cube.glb "Test cube"
```

See [server/README.md](server/README.md) for all endpoints and multipart fields.

### 3. Android app

1. Open this folder (`AR-application-main/`) in Android Studio (AGP 8.5.1, JDK 17, SDK 36).
2. Set `api_base_url` in `app/src/main/res/values/strings.xml` to your API address.
   Use the computer's LAN IP, not `localhost`, when running on a phone. The app already
   allows cleartext HTTP for local development.
3. Connect an ARCore-capable device and run the `app` configuration.

In the app, tap **Catalog** to browse/search models. Tap a model to download it, then tap a
detected plane to place it. Drag on screen to rotate a placed model. **Add to Cart** stores
the selected model; the **Cart** screen syncs to `/api/cart` and checks out via
`/api/orders`. **Upload Model** in the catalog uploads a `.glb`/`.gltf`/`.obj` file with an
optional thumbnail (merchant Option B).

The CMS portal (`cms/`, Vite + React) manages the same catalog and orders in a browser —
see `cms/` for `npm run dev`.

## Model format

Use `.glb` (glTF 2.0 binary). The in-app renderer supports:

- Mesh geometry with POSITION/NORMAL attributes
- Indexed and non-indexed triangles
- Node transforms (`matrix`, or translation/rotation/scale)
- `baseColorFactor` as a flat colour

It does **not** support textures, PBR materials, Draco/meshopt compression, or skins.
`.gltf` and `.obj` files can be stored and listed, but the AR renderer will show the
placeholder cube for them.

## Key files

| File | Purpose |
| --- | --- |
| `server/src/index.js` | Express app entry point |
| `server/src/db.js` | Mongo connection, GridFS bucket |
| `server/src/models.js` | Catalog CRUD endpoints |
| `app/.../catalog/` | Model list, search, upload UI, API client |
| `app/.../cart/` | Cart storage, `/api/cart` sync, checkout |
| `app/.../ArRenderer.kt` | ARCore session, planes, HDR light, collision, shadows |
| `app/.../rendering/GlbModel.kt` | GLB parsing and OpenGL ES 3.0 rendering |
| `app/.../rendering/PlacedModel.kt` | Placed model + bounding box state |
| `app/.../rendering/ShadowRenderer.kt` | Blob shadow under models |
| `cms/` | React merchant portal (products + orders) |

## Limitations

- Mutating endpoints require merchant auth when `MERCHANT_PASSWORD` is set on the server;
  keep the API on a trusted network regardless.
- The GLB renderer is intentionally small; for full PBR/textures, integrate a library such
  as SceneView/Filament and replace `GlbModel`.
- Model placement creates an anchor per tap and does not persist AR anchors in MongoDB.
