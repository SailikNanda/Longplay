export type Track = {
  id: number | string;
  artwork?: string;
  title: string;
  artist: string;
  album: string;
  src: string;
  hue: number;
  preview?: boolean;
};

const names: Array<[string, string, string]> = [
  ["Slow Tide", "Marlow Veil", "Night Harbors"],
  ["Paper Satellites", "Ines Okoro", "Low Orbit"],
  ["Amber Hours", "The Quiet Rooms", "Late Light"],
  ["Northbound", "Marlow Veil", "Night Harbors"],
  ["Glass Garden", "Theo Lindqvist", "Greenhouse"],
  ["Static Bloom", "Ines Okoro", "Low Orbit"],
  ["Long Way Home", "The Quiet Rooms", "Late Light"],
  ["Copper Sky", "Dune Assembly", "Mirage"],
  ["Driftwood", "Theo Lindqvist", "Greenhouse"],
  ["Midnight Transit", "Dune Assembly", "Mirage"],
  ["Soft Machines", "Ines Okoro", "Low Orbit"],
  ["Harbor Lights", "Marlow Veil", "Night Harbors"],
  ["Evergreen", "Theo Lindqvist", "Greenhouse"],
  ["Cinder Road", "Dune Assembly", "Mirage"],
  ["Last Train", "The Quiet Rooms", "Late Light"],
  ["Afterglow", "Marlow Veil", "Night Harbors"],
];

export const tracks: Track[] = names.map(([title, artist, album], i) => ({
  id: i + 1,
  title,
  artist,
  album,
  src: `https://www.soundhelix.com/examples/mp3/SoundHelix-Song-${i + 1}.mp3`,
  hue: (i * 47) % 360,
}));

export type Playlist = { id: string; name: string; description: string; trackIds: number[]; hue: number };

export const playlists: Playlist[] = [
  { id: "deep-focus", name: "Deep Focus", description: "Long, steady tracks for hours of work.", trackIds: [1, 3, 5, 9, 13, 16], hue: 210 },
  { id: "night-drive", name: "Night Drive", description: "Open roads after dark.", trackIds: [4, 8, 10, 12, 14], hue: 280 },
  { id: "slow-morning", name: "Slow Morning", description: "Coffee, light, and nowhere to be.", trackIds: [2, 7, 11, 15], hue: 35 },
  { id: "everything", name: "Everything", description: "The whole library, start to finish.", trackIds: tracks.map((t) => Number(t.id)), hue: 150 },
];

export function formatTime(s: number) {
  if (!Number.isFinite(s) || s < 0) return "0:00";
  const m = Math.floor(s / 60);
  const sec = Math.floor(s % 60);
  return `${m}:${sec.toString().padStart(2, "0")}`;
}

const API = "https://api.audius.co/v1";
type AudiusTrack = { id: string; title: string; user: { name: string }; genre?: string; artwork?: Record<string, string> | null };

function mapAudius(t: AudiusTrack, i: number): Track {
  return {
    id: t.id,
    title: t.title,
    artist: t.user.name,
    album: t.genre || "Single",
    src: `${API}/tracks/${t.id}/stream?app_name=Longplay`,
    hue: (i * 47) % 360,
    ...(t.artwork?.["480x480"] ? { artwork: t.artwork["480x480"] } : {}),
  };
}

export async function fetchTrending(): Promise<Track[]> {
  const r = await fetch(`${API}/tracks/trending?app_name=Longplay&limit=24`);
  if (!r.ok) return [];
  const j = (await r.json()) as { data: AudiusTrack[] };
  return j.data.map(mapAudius);
}

type ItunesTrack = { trackId: number; trackName: string; artistName: string; collectionName?: string; previewUrl?: string; artworkUrl100?: string };

export async function searchItunes(query: string): Promise<Track[]> {
  try {
    const r = await fetch(`https://itunes.apple.com/search?media=music&entity=song&limit=25&term=${encodeURIComponent(query)}`);
    if (!r.ok) return [];
    const j = (await r.json()) as { results: ItunesTrack[] };
    return j.results.filter((t) => t.previewUrl).map((t, i) => ({
      id: `it-${t.trackId}`,
      title: t.trackName,
      artist: t.artistName,
      album: t.collectionName || "Single",
      src: t.previewUrl as string,
      hue: (i * 47) % 360,
      preview: true,
      ...(t.artworkUrl100 ? { artwork: t.artworkUrl100.replace("100x100", "600x600") } : {}),
    }));
  } catch {
    return [];
  }
}

export async function searchMusic(query: string): Promise<Track[]> {
  const [it, au] = await Promise.all([searchItunes(query), searchAudius(query).catch(() => [])]);
  return [...it, ...au];
}

async function searchAudius(query: string): Promise<Track[]> {
  const r = await fetch(`${API}/tracks/search?app_name=Longplay&limit=30&query=${encodeURIComponent(query)}`);
  if (!r.ok) return [];
  const j = (await r.json()) as { data: AudiusTrack[] };
  return j.data.map(mapAudius);
}

export const YT_KEY_STORAGE = "longplay_youtube_key";

export async function findYoutubeId(query: string, key: string): Promise<string | null> {
  const cacheKey = `yt_id:${query.toLowerCase()}`;
  const cached = localStorage.getItem(cacheKey);
  if (cached) return cached;
  const r = await fetch(
    `https://www.googleapis.com/youtube/v3/search?part=snippet&type=video&videoEmbeddable=true&maxResults=1&q=${encodeURIComponent(query + " audio")}&key=${encodeURIComponent(key)}`,
  );
  if (!r.ok) return null;
  const j = (await r.json()) as { items?: Array<{ id: { videoId?: string } }> };
  const id = j.items?.[0]?.id.videoId ?? null;
  if (id) localStorage.setItem(cacheKey, id);
  return id;
}
