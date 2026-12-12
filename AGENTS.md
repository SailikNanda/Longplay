<!-- LOVABLE:BEGIN -->
> [!IMPORTANT]
> This project is connected to [Lovable](https://lovable.dev). Avoid rewriting
> published git history — force pushing, or rebasing/amending/squashing commits
> that are already pushed — as it rewrites history on Lovable's side and the
> user will likely lose their project history.
>
> Commits you push to the connected branch sync back to Lovable and show up in
> the editor, so keep the branch in a working state.

## What Lovable manages

Rules outside this block are the project's own. Change the pieces below in
Lovable, not by hand. With the [Lovable MCP](https://mcp.lovable.dev)
connected, `send_message` asks Lovable to do it; otherwise ask the user to
use the editor.

- **Database.** Do not add or edit `supabase/migrations/` or `drizzle/`.
  Ask Lovable to change the schema.
- **Generated files.** Do not edit a file whose header says it is automatically
  generated.
- **AI gateway.** Keep model calls on Lovable's gateway, and keep
  `LOVABLE_API_KEY` out of browser code.
- **Connectors.** Lovable provides native connectors. `list_connectors` shows
  which are enabled; `get_connector_setup_url` only returns the dashboard link. When a
  connector is enabled, calls go through the connector gateway and need
  `LOVABLE_API_KEY`. When Lovable does not provide one, users can bring their
  own key and store it in Secrets.
- **Secrets.** Lovable manages them. Do not put secret values in the repo.
<!-- LOVABLE:END -->

## Longplay music app
- Track and playlist data live in src/lib/tracks.ts as static data; move to Lovable Cloud when users need their own playlists. Why: no accounts yet.
- Player state lives in src/routes/index.tsx with one <audio> element. Why: single-page app keeps playback going across views.
- Full music catalog comes from the public Audius API (src/lib/tracks.ts, fetched in the browser, no key). Why: free, legal full-length streaming; Spotify's catalog can't be streamed in third-party apps.
- Search also queries the iTunes Search API (no key, CORS open) for mainstream songs; these play as 30-second previews and are marked "30s". Why: full mainstream tracks can't be legally streamed.
- Full mainstream songs play through the official YouTube IFrame player (visible, required by YouTube terms); the YouTube Data API key is entered by the user in the in-app Settings page and kept in localStorage. Why: user chose to paste the key in-app rather than as a project secret; falls back to 30s iTunes previews when no key or lookup fails.
