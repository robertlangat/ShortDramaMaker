import { useEffect, useState } from "react";
import {
  Alert, Box, Button, Card, CardContent, FormControlLabel, MenuItem, Stack, Switch, TextField, Typography,
} from "@mui/material";
import { post, put } from "../api";
import { DataTable, Grid, Loading, Page, fmtDate, useApi } from "../components/common";

interface Config {
  providers: Record<string, string>;
  available_providers: Record<string, string[]>;
  flags: Record<string, boolean | number>;
  credit_costs: Record<string, number>;
  credit_packages: unknown[];
  provider_unit_costs_usd: Record<string, number>;
  ad_reward_credits: number;
  privacy_policy_url: string;
  terms_url: string;
}

function JsonEditor({ label, value, onSave }: { label: string; value: unknown; onSave: (v: unknown) => Promise<void> }) {
  const [text, setText] = useState(JSON.stringify(value, null, 2));
  const [err, setErr] = useState<string | null>(null);
  useEffect(() => setText(JSON.stringify(value, null, 2)), [value]);
  return (
    <Card>
      <CardContent>
        <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 1 }}>{label}</Typography>
        {err && <Alert severity="error" sx={{ mb: 1 }}>{err}</Alert>}
        <TextField multiline minRows={6} fullWidth value={text} onChange={(e) => setText(e.target.value)}
          slotProps={{ input: { sx: { fontFamily: "monospace", fontSize: 13 } } }} />
        <Button sx={{ mt: 1 }} variant="contained" onClick={async () => {
          try { await onSave(JSON.parse(text)); setErr(null); } catch (e) { setErr((e as Error).message); }
        }}>Save</Button>
      </CardContent>
    </Card>
  );
}

export default function Settings() {
  const cfg = useApi<Config>("/api/v1/admin/config");
  const audit = useApi<{ action: string; target: string | null; created_at: string; actor_id: string }[]>("/api/v1/admin/audit-logs");
  const [msg, setMsg] = useState<string | null>(null);
  const save = (key: string) => async (value: unknown) => {
    await put(`/api/v1/admin/config/${key}`, value);
    setMsg(`Saved ${key}`);
    await cfg.reload();
    await audit.reload();
  };
  const c = cfg.data;
  const [push, setPush] = useState({ title: "", body: "" });

  return (
    <Page title="Configuration">
      {msg && <Alert severity="success" sx={{ mb: 2 }} onClose={() => setMsg(null)}>{msg}</Alert>}
      <Loading error={cfg.error} loading={cfg.loading} />
      {c && (
        <Stack spacing={3}>
          <Card><CardContent>
            <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 2 }}>AI providers (switch without an app release)</Typography>
            <Grid min={200}>
              {Object.entries(c.available_providers).filter(([k]) => k !== "render").map(([kind, names]) => (
                <TextField key={kind} select label={kind} value={c.providers[kind] ?? ""}
                  onChange={(e) => save("providers")({ ...c.providers, [kind]: e.target.value })}>
                  {names.map((n) => <MenuItem key={n} value={n}>{n === "dev" ? "dev (demo, sample media)" : n}</MenuItem>)}
                </TextField>
              ))}
            </Grid>
          </CardContent></Card>

          <Card><CardContent>
            <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 1 }}>Feature flags</Typography>
            <Box sx={{ display: "flex", flexWrap: "wrap", gap: 2 }}>
              {Object.entries(c.flags).map(([k, v]) => typeof v === "boolean" ? (
                <FormControlLabel key={k} label={k} control={
                  <Switch checked={v} onChange={(e) => save("flags")({ ...c.flags, [k]: e.target.checked })} />} />
              ) : (
                <TextField key={k} size="small" type="number" label={k} defaultValue={v}
                  onBlur={(e) => save("flags")({ ...c.flags, [k]: Number(e.target.value) })} />
              ))}
            </Box>
            <Typography variant="caption" color="text.secondary">
              Ads and billing stay off until production AdMob / Play credentials are configured on the server.
            </Typography>
          </CardContent></Card>

          <Grid min={340}>
            <JsonEditor label="Credit costs (generation limits)" value={c.credit_costs} onSave={save("credit_costs")} />
            <JsonEditor label="Credit packages & subscriptions" value={c.credit_packages} onSave={save("credit_packages")} />
            <JsonEditor label="Provider unit costs (USD) for cost monitoring" value={c.provider_unit_costs_usd} onSave={save("provider_unit_costs_usd")} />
          </Grid>

          <Card><CardContent>
            <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 2 }}>Legal links & rewards</Typography>
            <Stack spacing={2} sx={{ maxWidth: 560 }}>
              <TextField label="Privacy policy URL" defaultValue={c.privacy_policy_url} onBlur={(e) => save("privacy_policy_url")(e.target.value)} />
              <TextField label="Terms URL" defaultValue={c.terms_url} onBlur={(e) => save("terms_url")(e.target.value)} />
              <TextField label="Credits per rewarded ad" type="number" defaultValue={c.ad_reward_credits} onBlur={(e) => save("ad_reward_credits")(Number(e.target.value))} />
            </Stack>
          </CardContent></Card>

          <Card><CardContent>
            <Typography variant="subtitle1" sx={{ fontWeight: 700, mb: 2 }}>Push notification (all users)</Typography>
            <Stack spacing={2} sx={{ maxWidth: 560 }}>
              <TextField label="Title" value={push.title} onChange={(e) => setPush({ ...push, title: e.target.value })} />
              <TextField label="Message" multiline minRows={2} value={push.body} onChange={(e) => setPush({ ...push, body: e.target.value })} />
              <Button variant="contained" disabled={!push.title || !push.body} onClick={async () => {
                if (!window.confirm(`Send "${push.title}" to all users?`)) return;
                await post("/api/v1/admin/notifications", push);
                setPush({ title: "", body: "" });
                setMsg("Notification queued");
              }}>Send</Button>
            </Stack>
          </CardContent></Card>

          <Box>
            <Typography variant="h6" sx={{ mb: 1 }}>Audit log</Typography>
            <DataTable rows={audit.data ?? []} columns={[
              { key: "created_at", label: "When", render: (a) => fmtDate(a.created_at) },
              { key: "action", label: "Action" },
              { key: "target", label: "Target" },
              { key: "actor_id", label: "Admin" },
            ]} />
          </Box>
        </Stack>
      )}
    </Page>
  );
}
