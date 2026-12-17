import { useState } from "react";
import { BrowserRouter, NavLink, Navigate, Route, Routes } from "react-router-dom";
import {
  Alert, AppBar, Box, Button, Card, CardContent, CssBaseline, Drawer, List, ListItemButton,
  ListItemIcon, ListItemText, Stack, TextField, ThemeProvider, Toolbar, Typography, createTheme,
  useMediaQuery,
} from "@mui/material";
import DashboardIcon from "@mui/icons-material/Dashboard";
import PeopleIcon from "@mui/icons-material/People";
import WorkIcon from "@mui/icons-material/Work";
import MovieIcon from "@mui/icons-material/Movie";
import ShieldIcon from "@mui/icons-material/Shield";
import SettingsIcon from "@mui/icons-material/Settings";
import { firebaseEnabled, login, logout } from "./api";
import Overview from "./pages/Overview";
import Users from "./pages/Users";
import Jobs from "./pages/Jobs";
import Templates from "./pages/Templates";
import Moderation from "./pages/Moderation";
import Settings from "./pages/Settings";

const theme = createTheme({
  palette: {
    mode: "dark",
    primary: { main: "#8B5CF6" },
    secondary: { main: "#EC4899" },
    info: { main: "#22D3EE" },
    background: { default: "#0D0D12", paper: "#1C1C26" },
  },
  shape: { borderRadius: 12 },
  typography: { fontFamily: "Inter, system-ui, -apple-system, Segoe UI, Roboto, sans-serif" },
});

const NAV = [
  { to: "/", label: "Overview", icon: <DashboardIcon /> },
  { to: "/users", label: "Users & credits", icon: <PeopleIcon /> },
  { to: "/jobs", label: "Jobs", icon: <WorkIcon /> },
  { to: "/templates", label: "Templates", icon: <MovieIcon /> },
  { to: "/moderation", label: "Moderation", icon: <ShieldIcon /> },
  { to: "/settings", label: "Configuration", icon: <SettingsIcon /> },
];
const DRAWER = 240;

function Login({ onDone }: { onDone: () => void }) {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  return (
    <Box sx={{ minHeight: "100vh", display: "grid", placeItems: "center", p: 2 }}>
      <Card sx={{ width: "100%", maxWidth: 400 }}>
        <CardContent>
          <Typography variant="h5" sx={{ fontWeight: 800, mb: 0.5 }}>Short Drama Maker</Typography>
          <Typography color="text.secondary" sx={{ mb: 3 }}>Administrator sign-in</Typography>
          {!firebaseEnabled && (
            <Alert severity="warning" sx={{ mb: 2 }}>
              Firebase is not configured: using development sign-in. This only works against a backend in AUTH_MODE=dev.
            </Alert>
          )}
          {err && <Alert severity="error" sx={{ mb: 2 }}>{err}</Alert>}
          <Stack spacing={2} component="form" onSubmit={async (e) => {
            e.preventDefault();
            setBusy(true);
            try { await login(email, password); onDone(); } catch (ex) { setErr((ex as Error).message); } finally { setBusy(false); }
          }}>
            <TextField label="Email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoComplete="username" />
            {firebaseEnabled && (
              <TextField label="Password" type="password" value={password} onChange={(e) => setPassword(e.target.value)} required autoComplete="current-password" />
            )}
            <Button type="submit" variant="contained" size="large" disabled={busy}>Sign in</Button>
          </Stack>
        </CardContent>
      </Card>
    </Box>
  );
}

function Shell({ onLogout }: { onLogout: () => void }) {
  const desktop = useMediaQuery(theme.breakpoints.up("md"));
  const [open, setOpen] = useState(false);
  const nav = (
    <List>
      {NAV.map((n) => (
        <ListItemButton key={n.to} component={NavLink} to={n.to} end onClick={() => setOpen(false)}
          sx={{ mx: 1, borderRadius: 2, "&.active": { bgcolor: "rgba(139,92,246,0.2)" } }}>
          <ListItemIcon>{n.icon}</ListItemIcon>
          <ListItemText primary={n.label} />
        </ListItemButton>
      ))}
    </List>
  );
  return (
    <Box sx={{ display: "flex" }}>
      <AppBar position="fixed" sx={{ zIndex: (t) => t.zIndex.drawer + 1, background: "linear-gradient(90deg,#8B5CF6,#EC4899)" }}>
        <Toolbar>
          {!desktop && <Button color="inherit" onClick={() => setOpen(!open)}>Menu</Button>}
          <Typography variant="h6" sx={{ flexGrow: 1, fontWeight: 800 }}>Short Drama Maker Admin</Typography>
          <Button color="inherit" onClick={async () => { await logout(); onLogout(); }}>Sign out</Button>
        </Toolbar>
      </AppBar>
      <Drawer variant={desktop ? "permanent" : "temporary"} open={desktop || open} onClose={() => setOpen(false)}
        sx={{ width: DRAWER, "& .MuiDrawer-paper": { width: DRAWER, boxSizing: "border-box" } }}>
        <Toolbar />
        {nav}
      </Drawer>
      <Box component="main" sx={{ flexGrow: 1, p: { xs: 2, md: 4 }, minWidth: 0 }}>
        <Toolbar />
        <Routes>
          <Route path="/" element={<Overview />} />
          <Route path="/users" element={<Users />} />
          <Route path="/jobs" element={<Jobs />} />
          <Route path="/templates" element={<Templates />} />
          <Route path="/moderation" element={<Moderation />} />
          <Route path="/settings" element={<Settings />} />
          <Route path="*" element={<Navigate to="/" />} />
        </Routes>
      </Box>
    </Box>
  );
}

export default function App() {
  const [authed, setAuthed] = useState(false);
  return (
    <ThemeProvider theme={theme}>
      <CssBaseline />
      <BrowserRouter>
        {authed ? <Shell onLogout={() => setAuthed(false)} /> : <Login onDone={() => setAuthed(true)} />}
      </BrowserRouter>
    </ThemeProvider>
  );
}
