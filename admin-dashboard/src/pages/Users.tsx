import { useState } from "react";
import {
  Alert, Button, Chip, Dialog, DialogActions, DialogContent, DialogTitle, Stack, TextField,
} from "@mui/material";
import { patch, post } from "../api";
import { DataTable, Loading, Page, useApi } from "../components/common";

interface U {
  id: string; email: string | null; display_name: string | null; role: string;
  is_guest: boolean; credit_balance: number;
}

export default function Users() {
  const [q, setQ] = useState("");
  const [query, setQuery] = useState("");
  const users = useApi<U[]>(`/api/v1/admin/users?limit=100${query ? `&q=${encodeURIComponent(query)}` : ""}`);
  const [target, setTarget] = useState<U | null>(null);
  const [amount, setAmount] = useState("0");
  const [reason, setReason] = useState("");
  const [msg, setMsg] = useState<string | null>(null);

  const act = async (fn: () => Promise<unknown>) => {
    try {
      await fn();
      setMsg(null);
      await users.reload();
    } catch (e) {
      setMsg((e as Error).message);
    }
  };

  return (
    <Page title="Users" actions={
      <Stack direction="row" spacing={1}>
        <TextField size="small" placeholder="Search email or name" value={q} onChange={(e) => setQ(e.target.value)} />
        <Button variant="contained" onClick={() => setQuery(q)}>Search</Button>
      </Stack>
    }>
      {msg && <Alert severity="error" sx={{ mb: 2 }}>{msg}</Alert>}
      <Loading error={users.error} loading={users.loading} />
      <DataTable rows={users.data ?? []} columns={[
        { key: "email", label: "Email", render: (u) => u.email ?? (u.is_guest ? "Guest" : "—") },
        { key: "display_name", label: "Name" },
        { key: "role", label: "Role", render: (u) => <Chip size="small" label={u.role} color={u.role === "admin" ? "secondary" : "default"} /> },
        { key: "credit_balance", label: "Credits" },
        { key: "actions", label: "", render: (u) => (
          <Stack direction="row" spacing={1}>
            <Button size="small" onClick={() => { setTarget(u); setAmount("0"); setReason(""); }}>Credits</Button>
            <Button size="small" onClick={() => act(() => patch(`/api/v1/admin/users/${u.id}`, { role: u.role === "admin" ? "user" : "admin" }))}>
              {u.role === "admin" ? "Revoke admin" : "Make admin"}
            </Button>
            <Button size="small" color="error" onClick={() => act(() => patch(`/api/v1/admin/users/${u.id}`, { is_suspended: true }))}>Suspend</Button>
          </Stack>
        ) },
      ]} />
      <Dialog open={target !== null} onClose={() => setTarget(null)}>
        <DialogTitle>Adjust credits — {target?.email ?? target?.id}</DialogTitle>
        <DialogContent>
          <Stack spacing={2} sx={{ mt: 1, minWidth: 320 }}>
            <TextField label="Amount (negative to deduct)" type="number" value={amount} onChange={(e) => setAmount(e.target.value)} />
            <TextField label="Reason (recorded in audit log)" value={reason} onChange={(e) => setReason(e.target.value)} />
          </Stack>
        </DialogContent>
        <DialogActions>
          <Button onClick={() => setTarget(null)}>Cancel</Button>
          <Button variant="contained" disabled={reason.length < 3 || Number(amount) === 0} onClick={() => {
            const t = target!;
            setTarget(null);
            void act(() => post(`/api/v1/admin/users/${t.id}/credits`, {
              amount: Number(amount), reason, request_id: crypto.randomUUID(),
            }));
          }}>Apply</Button>
        </DialogActions>
      </Dialog>
    </Page>
  );
}
