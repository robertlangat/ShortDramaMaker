import { useState } from "react";
import {
  Alert, Button, Dialog, DialogActions, DialogContent, DialogTitle, FormControlLabel, MenuItem,
  Stack, Switch, TextField,
} from "@mui/material";
import { del, post, put } from "../api";
import { DataTable, Loading, Page, useApi } from "../components/common";

interface T {
  id?: string; slug: string; kind: "drama" | "photo"; title: string; category: string;
  description: string; is_featured: boolean; usage_count?: number; data: Record<string, unknown>;
  active?: boolean;
}
const EMPTY: T = { slug: "", kind: "drama", title: "", category: "comedy", description: "", is_featured: false, data: { idea: "", duration_s: 30 } };

export default function Templates() {
  const list = useApi<T[]>("/api/v1/admin/templates");
  const [edit, setEdit] = useState<T | null>(null);
  const [json, setJson] = useState("{}");
  const [err, setErr] = useState<string | null>(null);

  const open = (t: T) => { setEdit(t); setJson(JSON.stringify(t.data, null, 2)); setErr(null); };
  const save = async () => {
    if (!edit) return;
    try {
      const body = { ...edit, data: JSON.parse(json), active: true };
      delete (body as Partial<T>).usage_count;
      if (edit.id) await put(`/api/v1/admin/templates/${edit.id}`, body);
      else await post("/api/v1/admin/templates", body);
      setEdit(null);
      await list.reload();
    } catch (e) {
      setErr((e as Error).message);
    }
  };

  return (
    <Page title="Templates" actions={<Button variant="contained" onClick={() => open(EMPTY)}>New template</Button>}>
      <Alert severity="info" sx={{ mb: 2 }}>Templates go live in the app immediately — no app release needed.</Alert>
      <Loading error={list.error} loading={list.loading} />
      <DataTable rows={list.data ?? []} columns={[
        { key: "title", label: "Title" },
        { key: "kind", label: "Kind" },
        { key: "category", label: "Genre" },
        { key: "usage_count", label: "Uses" },
        { key: "is_featured", label: "Featured", render: (t) => (t.is_featured ? "Yes" : "") },
        { key: "active", label: "Active", render: (t) => (t.active === false ? "No" : "Yes") },
        { key: "x", label: "", render: (t) => (
          <Stack direction="row" spacing={1}>
            <Button size="small" onClick={() => open(t)}>Edit</Button>
            <Button size="small" color="error" onClick={async () => { await del(`/api/v1/admin/templates/${t.id}`); await list.reload(); }}>Deactivate</Button>
          </Stack>
        ) },
      ]} />
      <Dialog open={edit !== null} onClose={() => setEdit(null)} fullWidth maxWidth="sm">
        <DialogTitle>{edit?.id ? "Edit template" : "New template"}</DialogTitle>
        <DialogContent>
          {err && <Alert severity="error" sx={{ mb: 2 }}>{err}</Alert>}
          {edit && (
            <Stack spacing={2} sx={{ mt: 1 }}>
              <TextField label="Slug (a-z, 0-9, -)" value={edit.slug} onChange={(e) => setEdit({ ...edit, slug: e.target.value })} />
              <TextField label="Title" value={edit.title} onChange={(e) => setEdit({ ...edit, title: e.target.value })} />
              <TextField select label="Kind" value={edit.kind} onChange={(e) => setEdit({ ...edit, kind: e.target.value as T["kind"] })}>
                <MenuItem value="drama">Drama (story idea)</MenuItem>
                <MenuItem value="photo">Photo to drama</MenuItem>
              </TextField>
              <TextField label="Genre / category" value={edit.category} onChange={(e) => setEdit({ ...edit, category: e.target.value })} />
              <TextField label="Description" multiline minRows={2} value={edit.description} onChange={(e) => setEdit({ ...edit, description: e.target.value })} />
              <FormControlLabel control={<Switch checked={edit.is_featured} onChange={(e) => setEdit({ ...edit, is_featured: e.target.checked })} />} label="Featured on home screen" />
              <TextField label="Template data (JSON: idea, duration_s, characters, default_style…)" multiline minRows={6} value={json} onChange={(e) => setJson(e.target.value)} sx={{ fontFamily: "monospace" }} />
            </Stack>
          )}
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setEdit(null)}>Cancel</Button>
          <Button variant="contained" onClick={save}>Save</Button>
        </DialogActions>
      </Dialog>
    </Page>
  );
}
