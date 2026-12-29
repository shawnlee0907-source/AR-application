import { useEffect, useRef, useState } from 'react';
import { deleteModel, listModels, updateModel, uploadModel } from '../api.js';

const EMPTY_FORM = {
  name: '',
  description: '',
  price: '',
  sizeMm: '',
  format: '',
};

export default function Products() {
  const [models, setModels] = useState([]);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [editing, setEditing] = useState(null); // null | 'new' | model doc
  const [form, setForm] = useState(EMPTY_FORM);
  const [file, setFile] = useState(null);
  const [thumb, setThumb] = useState(null);
  const [busy, setBusy] = useState(false);
  const fileRef = useRef(null);
  const thumbRef = useRef(null);

  async function refresh() {
    try {
      const data = await listModels();
      setModels(data.models);
      setError('');
    } catch (e) {
      setError(e.message);
    }
  }

  useEffect(() => { refresh(); }, []);

  function openNew() {
    setEditing('new');
    setForm(EMPTY_FORM);
    setFile(null);
    setThumb(null);
  }

  function openEdit(m) {
    setEditing(m);
    setForm({
      name: m.name,
      description: m.description || '',
      price: m.price ?? '',
      sizeMm: m.sizeMm ?? '',
      format: m.format || '',
    });
    setFile(null);
    setThumb(null);
  }

  async function onSubmit(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    setNotice('');
    try {
      if (editing === 'new') {
        if (!file) throw new Error('Choose a model file (.glb/.gltf/.obj)');
        const fd = new FormData();
        fd.append('file', file);
        if (thumb) fd.append('thumbnail', thumb);
        fd.append('name', form.name);
        fd.append('description', form.description);
        if (form.price !== '') fd.append('price', form.price);
        if (form.sizeMm !== '') fd.append('sizeMm', form.sizeMm);
        fd.append('format', form.format || file.name.split('.').pop());
        await uploadModel(fd);
        setNotice('Model uploaded.');
      } else {
        await updateModel(editing.id, {
          name: form.name,
          description: form.description,
          price: form.price === '' ? null : Number(form.price),
          sizeMm: form.sizeMm === '' ? null : Number(form.sizeMm),
        });
        setNotice('Model updated.');
      }
      setEditing(null);
      await refresh();
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  async function onDelete(m) {
    if (!confirm(`Delete "${m.name}"? This removes the 3D file too.`)) return;
    try {
      await deleteModel(m.id);
      await refresh();
    } catch (err) {
      setError(err.message);
    }
  }

  return (
    <div>
      <div className="page-head">
        <h1>Products</h1>
        <button onClick={openNew}>+ Upload model</button>
      </div>
      {error && <p className="error">{error}</p>}
      {notice && <p className="notice">{notice}</p>}

      <div className="grid">
        {models.map((m) => (
          <div className="card model-card" key={m.id}>
            {m.thumbnailUrl ? (
              <img src={m.thumbnailUrl} alt={m.name} />
            ) : (
              <div className="thumb-placeholder">{m.format?.toUpperCase()}</div>
            )}
            <div className="model-info">
              <h3>{m.name}</h3>
              <p className="muted">
                {m.format?.toUpperCase()} · {(m.sizeBytes / 1024).toFixed(1)} KB
                {m.sizeMm ? ` · ${m.sizeMm} mm` : ''}
                {m.price != null ? ` · $${m.price}` : ''}
              </p>
              {m.description && <p className="muted">{m.description}</p>}
            </div>
            <div className="row-actions">
              <button className="secondary" onClick={() => openEdit(m)}>Edit</button>
              <button className="danger" onClick={() => onDelete(m)}>Delete</button>
            </div>
          </div>
        ))}
        {models.length === 0 && <p className="muted">No models yet. Upload one to get started.</p>}
      </div>

      {editing && (
        <div className="modal-backdrop" onClick={() => !busy && setEditing(null)}>
          <form className="card modal" onClick={(e) => e.stopPropagation()} onSubmit={onSubmit}>
            <h2>{editing === 'new' ? 'Upload model' : `Edit: ${editing.name}`}</h2>

            {editing === 'new' && (
              <>
                <label>
                  Model file (.glb / .gltf / .obj)
                  <input
                    ref={fileRef}
                    type="file"
                    accept=".glb,.gltf,.obj"
                    onChange={(e) => setFile(e.target.files[0] || null)}
                    required
                  />
                </label>
                <label>
                  Thumbnail image (optional)
                  <input
                    ref={thumbRef}
                    type="file"
                    accept="image/*"
                    onChange={(e) => setThumb(e.target.files[0] || null)}
                  />
                </label>
              </>
            )}

            <label>
              Name
              <input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required />
            </label>
            <label>
              Description
              <textarea
                value={form.description}
                onChange={(e) => setForm({ ...form, description: e.target.value })}
                rows={2}
              />
            </label>
            <div className="form-row">
              <label>
                Price (USD)
                <input
                  type="number"
                  min="0"
                  step="0.01"
                  value={form.price}
                  onChange={(e) => setForm({ ...form, price: e.target.value })}
                />
              </label>
              <label>
                Physical size (mm)
                <input
                  type="number"
                  min="0"
                  value={form.sizeMm}
                  onChange={(e) => setForm({ ...form, sizeMm: e.target.value })}
                />
              </label>
            </div>

            <div className="modal-actions">
              <button type="button" className="secondary" onClick={() => setEditing(null)} disabled={busy}>
                Cancel
              </button>
              <button type="submit" disabled={busy}>
                {busy ? 'Saving…' : editing === 'new' ? 'Upload' : 'Save'}
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
