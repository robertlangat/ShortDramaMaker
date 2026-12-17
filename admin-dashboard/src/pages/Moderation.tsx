import { Box, Button, Chip, Stack, Typography } from "@mui/material";
import { post } from "../api";
import { DataTable, Loading, Page, fmtDate, useApi } from "../components/common";

interface Report { id: string; project_id: string | null; reason: string; details: string | null; created_at: string }
interface Event { id: string; surface: string; categories: string[]; excerpt: string | null; created_at: string }

export default function Moderation() {
  const reports = useApi<Report[]>("/api/v1/admin/reports?status=open");
  const events = useApi<Event[]>("/api/v1/admin/moderation-events");
  const resolve = async (id: string, action: string) => {
    await post(`/api/v1/admin/reports/${id}/resolve`, { action });
    await reports.reload();
  };
  return (
    <Page title="Content moderation">
      <Typography variant="h6" sx={{ mb: 1 }}>Reported content</Typography>
      <Loading error={reports.error} loading={reports.loading} />
      <DataTable rows={reports.data ?? []} empty="No open reports." columns={[
        { key: "created_at", label: "Reported", render: (r) => fmtDate(r.created_at) },
        { key: "reason", label: "Reason", render: (r) => <Chip size="small" label={r.reason} color={r.reason === "minor_safety" ? "error" : "default"} /> },
        { key: "details", label: "Details" },
        { key: "project_id", label: "Project" },
        { key: "a", label: "", render: (r) => (
          <Stack direction="row" spacing={1}>
            <Button size="small" onClick={() => resolve(r.id, "dismiss")}>Dismiss</Button>
            <Button size="small" color="warning" onClick={() => resolve(r.id, "remove_content")}>Remove content</Button>
            <Button size="small" color="error" onClick={() => resolve(r.id, "suspend_user")}>Remove + suspend</Button>
          </Stack>
        ) },
      ]} />
      <Box sx={{ mt: 4 }}>
        <Typography variant="h6" sx={{ mb: 1 }}>Blocked prompts</Typography>
        <DataTable rows={events.data ?? []} columns={[
          { key: "created_at", label: "When", render: (e) => fmtDate(e.created_at) },
          { key: "surface", label: "Surface" },
          { key: "categories", label: "Categories", render: (e) => e.categories.join(", ") },
          { key: "excerpt", label: "Excerpt", render: (e) => e.excerpt?.slice(0, 140) ?? "" },
        ]} />
      </Box>
    </Page>
  );
}
