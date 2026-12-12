import { createFileRoute } from "@tanstack/react-router";
import { useEffect, useMemo, useRef, useState } from "react";
import {
  Home, Library, Pause, Play, Repeat, Search, Shuffle, SkipBack, SkipForward, Volume2, VolumeX, Music2, ChevronDown, Settings,
} from "lucide-react";
import { findYoutubeId, YT_KEY_STORAGE, fetchTrending, formatTime, playlists, searchMusic, tracks, type Track } from "@/lib/tracks";
import { useQuery } from "@tanstack/react-query";

export const Route = createFileRoute("/")({
  head: () => ({
    meta: [
      { title: "Longplay — music for long listening" },
      { name: "description", content: "Stream long-form albums and playlists, with a player that keeps going." },
      { property: "og:title", content: "Longplay" },
      { property: "og:description", content: "Stream long-form albums and playlists, with a player that keeps going." },
      { property: "og:type", content: "website" },
      { name: "twitter:card", content: "summary_large_image" },
    ],
  }),
  component: Index,
});

function Cover({ hue, size = "md", label, src }: { hue: number; size?: "sm" | "md" | "lg"; label: string; src?: string | undefined }) {
  const cls = size === "sm" ? "h-12 w-12 text-xs" : size === "lg" ? "h-48 w-48 text-4xl" : "h-full w-full text-2xl";
  if (src) return <img src={src} alt="" loading="lazy" className={`${cls} shrink-0 rounded-md object-cover shadow-lg`} />;
  return (
    <div
      aria-hidden
      className={`${cls} shrink-0 rounded-md flex items-end p-2 font-bold text-foreground/90 shadow-lg`}
      style={{ background: `linear-gradient(135deg, oklch(0.6 0.15 ${hue}), oklch(0.3 0.1 ${(hue + 60) % 360}))` }}
    >
      {size !== "sm" && <span className="leading-none">{label}</span>}
    </div>
  );
}

function Index() {
  const audioRef = useRef<HTMLAudioElement>(null);
  const [view, setView] = useState<string>("home");
  const [query, setQuery] = useState("");
  const [queue, setQueue] = useState<Track[]>(tracks);
  const [index, setIndex] = useState(0);
  const [playing, setPlaying] = useState(false);
  const [time, setTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [volume, setVolume] = useState(0.8);
  const [muted, setMuted] = useState(false);
  const [shuffle, setShuffle] = useState(false);
  const [repeat, setRepeat] = useState(false);
  const [full, setFull] = useState(false);

  const [debounced, setDebounced] = useState("");
  useEffect(() => { const t = setTimeout(() => setDebounced(query.trim()), 400); return () => clearTimeout(t); }, [query]);
  const trending = useQuery({ queryKey: ["trending"], queryFn: fetchTrending, staleTime: 600_000 });
  const results = useQuery({ queryKey: ["search", debounced], queryFn: () => searchMusic(debounced), enabled: debounced.length > 1 });
  const trendingList = trending.data ?? [];
  const resultList = results.data ?? [];

  useEffect(() => { if (trendingList.length && queue === tracks && !playing) setQueue(trendingList); }, [trendingList]); // eslint-disable-line react-hooks/exhaustive-deps
  const current = queue[index];
  const playlist = playlists.find((p) => p.id === view);

  const visible = useMemo(() => {
    if (playlist) return playlist.trackIds.map((id) => tracks.find((t) => t.id === id)).filter((t): t is Track => !!t);
    return tracks;
  }, [playlist]);

  // YouTube full-song playback (key saved on this device in Settings)
  const [ytKey, setYtKey] = useState("");
  const [keyDraft, setKeyDraft] = useState("");
  useEffect(() => { const k = localStorage.getItem(YT_KEY_STORAGE) || ""; setYtKey(k); setKeyDraft(k); }, []);
  const ytLookup = useQuery({
    queryKey: ["yt", current?.id, ytKey],
    queryFn: () => findYoutubeId(`${current?.title} ${current?.artist}`, ytKey),
    enabled: !!ytKey && !!current?.preview,
    staleTime: Infinity,
  });
  const ytId = ytKey && current?.preview ? (ytLookup.data ?? null) : null;
  const useYt = !!ytId;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const ytRef = useRef<any>(null);
  const ytHost = useRef<HTMLDivElement>(null);
  const nextRef = useRef<() => void>(() => {});
  const repeatRef = useRef(repeat);
  repeatRef.current = repeat;
  const playingRef = useRef(playing);
  playingRef.current = playing;

  useEffect(() => {
    if (!ytId) { ytRef.current?.pauseVideo?.(); return; }
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const w = window as any;
    const create = () => {
      if (ytRef.current?.loadVideoById) {
        if (playingRef.current) ytRef.current.loadVideoById(ytId); else ytRef.current.cueVideoById(ytId);
        return;
      }
      ytRef.current = new w.YT.Player(ytHost.current, {
        videoId: ytId,
        playerVars: { autoplay: 1, playsinline: 1, rel: 0 },
        events: {
          onReady: (e: { target: { setVolume: (v: number) => void; playVideo: () => void } }) => { e.target.setVolume(Math.round((muted ? 0 : volume) * 100)); if (playingRef.current) e.target.playVideo(); },
          onStateChange: (e: { data: number }) => {
            if (e.data === 0) { if (repeatRef.current) { ytRef.current.seekTo(0); ytRef.current.playVideo(); } else nextRef.current(); }
            if (e.data === 1) setPlaying(true);
          },
        },
      });
    };
    if (w.YT?.Player) create();
    else {
      const prevReady = w.onYouTubeIframeAPIReady;
      w.onYouTubeIframeAPIReady = () => { prevReady?.(); create(); };
      if (!document.getElementById("yt-api")) {
        const sc = document.createElement("script"); sc.id = "yt-api"; sc.src = "https://www.youtube.com/iframe_api"; document.head.appendChild(sc);
      }
    }
  }, [ytId]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (!useYt) return;
    const t = setInterval(() => {
      const p = ytRef.current;
      if (p?.getCurrentTime) { setTime(p.getCurrentTime()); setDuration(p.getDuration() || 0); }
    }, 500);
    return () => clearInterval(t);
  }, [useYt]);

  useEffect(() => {
    const a = audioRef.current;
    if (a) a.volume = muted ? 0 : volume;
    ytRef.current?.setVolume?.(Math.round((muted ? 0 : volume) * 100));
  }, [volume, muted]);

  useEffect(() => {
    const a = audioRef.current;
    if (!current) return;
    if (useYt) {
      a?.pause();
      if (playing) ytRef.current?.playVideo?.(); else ytRef.current?.pauseVideo?.();
      return;
    }
    // wait for the YouTube lookup before falling back to the 30s preview
    if (ytKey && current.preview && ytLookup.isPending) return;
    if (!a) return;
    if (playing) a.play().catch(() => setPlaying(false));
    else a.pause();
  }, [playing, current, useYt, ytLookup.isPending]); // eslint-disable-line react-hooks/exhaustive-deps

  function seek(t: number) {
    if (useYt) ytRef.current?.seekTo?.(t, true);
    else { const a = audioRef.current; if (a) a.currentTime = t; }
  }

  function playFrom(list: Track[], i: number) {
    setQueue(list);
    setIndex(i);
    setPlaying(true);
  }
  function next() {
    if (shuffle) setIndex(Math.floor(Math.random() * queue.length));
    else setIndex((i) => (i + 1) % queue.length);
    setPlaying(true);
  }
  nextRef.current = next;
  function prev() {
    if (time > 3) { seek(0); return; }
    setIndex((i) => (i - 1 + queue.length) % queue.length);
    setPlaying(true);
  }

  const navItem = (id: string, label: string, Icon: typeof Home) => (
    <button
      onClick={() => setView(id)}
      className={`flex w-full items-center gap-3 rounded-md px-3 py-2 text-sm font-medium transition-colors ${view === id ? "bg-sidebar-accent text-foreground" : "text-muted-foreground hover:text-foreground"}`}
    >
      <Icon className="h-5 w-5" /> {label}
    </button>
  );

  return (
    <div className="flex h-screen flex-col bg-background font-sans text-foreground">
      <div className="flex min-h-0 flex-1">
        <aside className="hidden w-64 shrink-0 flex-col gap-6 bg-sidebar p-4 md:flex">
          <div className="flex items-center gap-2 px-3 text-xl font-bold">
            <Music2 className="h-6 w-6 text-primary" /> Longplay
          </div>
          <nav className="space-y-1">
            {navItem("home", "Home", Home)}
            {navItem("search", "Search", Search)}
            {navItem("settings", "Settings", Settings)}
          </nav>
          <div className="min-h-0 flex-1 overflow-y-auto">
            <div className="mb-2 flex items-center gap-2 px-3 text-xs font-bold uppercase tracking-wider text-muted-foreground">
              <Library className="h-4 w-4" /> Your library
            </div>
            {playlists.map((p, n) => (
              <button key={p.id} onClick={() => setView(p.id)}
                className={`flex w-full items-center gap-3 rounded-md p-2 text-left transition-colors hover:bg-sidebar-accent ${view === p.id ? "bg-sidebar-accent" : ""}`}>
                <Cover hue={p.hue} size="sm" label={p.name} src={trendingList[n]?.artwork} />
                <div className="min-w-0">
                  <div className="truncate text-sm font-medium">{p.name}</div>
                  <div className="text-xs text-muted-foreground">{p.trackIds.length} tracks</div>
                </div>
              </button>
            ))}
          </div>
        </aside>

        <main className="min-w-0 flex-1 overflow-y-auto">
          {view === "home" && (
            <section className="p-6">
              <h1 className="text-3xl font-bold">Good listening</h1>
              <p className="mt-1 text-muted-foreground">Long tracks, no interruptions. Pick a mood and let it run.</p>
              <div className="mt-6 grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4">
                {playlists.map((p, n) => (
                  <button key={p.id} onClick={() => setView(p.id)} className="group rounded-lg bg-card p-3 text-left transition-colors hover:bg-accent">
                    <div className="relative aspect-square">
                      <Cover hue={p.hue} label={p.name} src={trendingList[n]?.artwork} />
                      <span
                        role="button"
                        aria-label={`Play ${p.name}`}
                        onClick={(e) => { e.stopPropagation(); const list = p.trackIds.map((id) => tracks.find((t) => t.id === id)).filter((t): t is Track => !!t); playFrom(list, 0); }}
                        className="absolute bottom-2 right-2 flex h-11 w-11 items-center justify-center rounded-full bg-primary text-primary-foreground shadow-xl transition-transform group-hover:scale-105"
                      >
                        <Play className="h-5 w-5 fill-current" />
                      </span>
                    </div>
                    <div className="mt-3 font-medium">{p.name}</div>
                    <div className="line-clamp-2 text-sm text-muted-foreground">{p.description}</div>
                  </button>
                ))}
              </div>
              <h2 className="mt-10 mb-2 text-xl font-bold">Trending now</h2>
              {trending.isPending ? <p className="text-muted-foreground">Loading trending music…</p>
                : trendingList.length ? <TrackList list={trendingList} current={current} playing={playing} onPlay={(i) => playFrom(trendingList, i)} />
                : <p className="text-muted-foreground">Trending music couldn't load right now.</p>}
              <h2 className="mt-10 mb-2 text-xl font-bold">Longplay picks</h2>
              <TrackList list={visible} current={current} playing={playing} onPlay={(i) => playFrom(visible, i)} />
            </section>
          )}

          {view === "settings" && (
            <section className="max-w-xl p-6">
              <h1 className="text-2xl font-bold">Settings</h1>
              <h2 className="mt-6 font-bold">YouTube key for full songs</h2>
              <p className="mt-1 text-sm text-muted-foreground">Famous songs play as 30-second previews. Paste a free YouTube key to play them in full through YouTube's player. It's saved on this device only.</p>
              <form className="mt-4 flex gap-2" onSubmit={(e) => { e.preventDefault(); const k = keyDraft.trim(); if (k) localStorage.setItem(YT_KEY_STORAGE, k); else localStorage.removeItem(YT_KEY_STORAGE); setYtKey(k); }}>
                <input type="password" value={keyDraft} onChange={(e) => setKeyDraft(e.target.value)} placeholder="AIza..." aria-label="YouTube key"
                  className="min-w-0 flex-1 rounded-md bg-secondary px-3 py-2 text-sm outline-hidden focus:ring-2 focus:ring-ring" />
                <button type="submit" className="shrink-0 rounded-md bg-primary px-4 py-2 text-sm font-medium text-primary-foreground">Save</button>
              </form>
              <p className="mt-2 text-sm">{ytKey ? <span className="text-primary">Key saved. Famous songs now play in full.</span> : <span className="text-muted-foreground">No key saved.</span>}</p>
              {ytKey && current?.preview && ytLookup.data === null && <p className="mt-1 text-sm text-destructive">YouTube didn't accept the key or the daily limit is used up. Playing previews for now.</p>}
              <ol className="mt-6 list-decimal space-y-1 pl-5 text-sm text-muted-foreground">
                <li>Open <a className="text-primary underline" href="https://console.cloud.google.com/" target="_blank" rel="noreferrer">console.cloud.google.com</a> and sign in.</li>
                <li>Create a project with any name.</li>
                <li>Search for "YouTube Data API v3" and click Enable.</li>
                <li>Go to Credentials, then Create credentials, then API key, and copy it here.</li>
              </ol>
              <p className="mt-3 text-xs text-muted-foreground">Free, no credit card. About 100 new song lookups a day; songs you've played before don't count.</p>
            </section>
          )}

          {view === "library" && (
            <section className="p-4">
              <h1 className="mb-4 text-2xl font-bold">Your library</h1>
              {playlists.map((p, n) => (
                <button key={p.id} onClick={() => setView(p.id)} className="flex w-full items-center gap-3 rounded-md p-2 text-left hover:bg-accent">
                  <Cover hue={p.hue} size="sm" label={p.name} src={trendingList[n]?.artwork} />
                  <div className="min-w-0"><div className="truncate font-medium">{p.name}</div><div className="text-xs text-muted-foreground">{p.trackIds.length} tracks</div></div>
                </button>
              ))}
            </section>
          )}

          {view === "search" && (
            <section className="p-6">
              <label className="relative block max-w-md">
                <Search className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
                <input autoFocus value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Songs, artists or albums"
                  aria-label="Search music"
                  className="w-full rounded-full bg-secondary py-3 pl-10 pr-4 text-sm outline-hidden focus:ring-2 focus:ring-ring" />
              </label>
              <div className="mt-6">
                {debounced.length < 2 ? <p className="text-muted-foreground">Search millions of free tracks from independent artists.</p>
                  : results.isPending ? <p className="text-muted-foreground">Searching…</p>
                  : resultList.length ? <TrackList list={resultList} current={current} playing={playing} onPlay={(i) => playFrom(resultList, i)} />
                  : <p className="text-muted-foreground">Nothing matches “{debounced}”.</p>}
              </div>
            </section>
          )}

          {playlist && (
            <section>
              <div className="flex items-end gap-6 p-6" style={{ background: `linear-gradient(to bottom, oklch(0.45 0.12 ${playlist.hue}), transparent)` }}>
                <Cover hue={playlist.hue} size="lg" label={playlist.name} src={trendingList[playlists.indexOf(playlist)]?.artwork} />
                <div className="min-w-0">
                  <div className="text-xs font-bold uppercase">Playlist</div>
                  <h1 className="truncate text-4xl font-bold md:text-6xl">{playlist.name}</h1>
                  <p className="mt-2 text-muted-foreground">{playlist.description}</p>
                </div>
              </div>
              <div className="px-6 pb-6">
                <button onClick={() => playFrom(visible, 0)} aria-label={`Play ${playlist.name}`}
                  className="mb-4 flex h-14 w-14 items-center justify-center rounded-full bg-primary text-primary-foreground shadow-xl transition-transform hover:scale-105">
                  <Play className="h-6 w-6 fill-current" />
                </button>
                <TrackList list={visible} current={current} playing={playing} onPlay={(i) => playFrom(visible, i)} />
              </div>
            </section>
          )}
        </main>
      </div>

      <footer className="grid grid-cols-[minmax(0,1fr)_auto] items-center gap-4 border-t border-border bg-sidebar px-4 py-3 md:grid-cols-[1fr_2fr_1fr]">
        <div role="button" tabIndex={0} aria-label="Open now playing" onClick={() => current && setFull(true)} onKeyDown={(e) => { if (e.key === "Enter") setFull(true); }} className="flex min-w-0 cursor-pointer items-center gap-3">
          {current && <Cover hue={current.hue} size="sm" label={current.title} src={current.artwork} />}
          <div className="min-w-0">
            <div className="truncate text-sm font-medium">{current?.title}</div>
            <div className="truncate text-xs text-muted-foreground">{current?.artist}</div>
          </div>
        </div>
        <div className="flex flex-col items-center gap-1">
          <div className="flex items-center gap-4">
            <button aria-label="Shuffle" aria-pressed={shuffle} onClick={() => setShuffle(!shuffle)} className={`hidden md:block ${shuffle ? "text-primary" : "text-muted-foreground hover:text-foreground"}`}><Shuffle className="h-4 w-4" /></button>
            <button aria-label="Previous" onClick={prev} className="text-muted-foreground hover:text-foreground"><SkipBack className="h-5 w-5 fill-current" /></button>
            <button aria-label={playing ? "Pause" : "Play"} onClick={() => setPlaying(!playing)} className="flex h-9 w-9 items-center justify-center rounded-full bg-foreground text-background transition-transform hover:scale-105">
              {playing ? <Pause className="h-4 w-4 fill-current" /> : <Play className="h-4 w-4 fill-current" />}
            </button>
            <button aria-label="Next" onClick={next} className="text-muted-foreground hover:text-foreground"><SkipForward className="h-5 w-5 fill-current" /></button>
            <button aria-label="Repeat" aria-pressed={repeat} onClick={() => setRepeat(!repeat)} className={`hidden md:block ${repeat ? "text-primary" : "text-muted-foreground hover:text-foreground"}`}><Repeat className="h-4 w-4" /></button>
          </div>
          <div className="hidden w-full max-w-xl items-center gap-2 text-xs text-muted-foreground md:flex">
            <span className="w-10 text-right tabular-nums">{formatTime(time)}</span>
            <input type="range" min={0} max={duration || 0} step={1} value={time} aria-label="Seek"
              onChange={(e) => seek(Number(e.target.value))}
              className="h-1 flex-1 accent-primary" />
            <span className="w-10 tabular-nums">{formatTime(duration)}</span>
          </div>
        </div>
        <div className="hidden items-center justify-end gap-2 md:flex">
          <button aria-label={muted ? "Unmute" : "Mute"} onClick={() => setMuted(!muted)} className="text-muted-foreground hover:text-foreground">
            {muted ? <VolumeX className="h-5 w-5" /> : <Volume2 className="h-5 w-5" />}
          </button>
          <input type="range" min={0} max={1} step={0.01} value={muted ? 0 : volume} aria-label="Volume"
            onChange={(e) => { setVolume(Number(e.target.value)); setMuted(false); }} className="h-1 w-28 accent-primary" />
        </div>
        <audio
          ref={audioRef}
          src={useYt ? undefined : current?.src}
          preload="metadata"
          onTimeUpdate={(e) => setTime(e.currentTarget.currentTime)}
          onLoadedMetadata={(e) => setDuration(e.currentTarget.duration)}
          onEnded={() => { const a = audioRef.current; if (repeat && a) { a.currentTime = 0; a.play(); } else next(); }}
        />
      </footer>
      {full && current && (
        <div role="dialog" aria-label="Now playing" className="fixed inset-0 z-50 flex flex-col overflow-y-auto px-6 pb-8 pt-4"
          style={{ background: `linear-gradient(to bottom, oklch(0.45 0.1 ${current.hue}), oklch(0.15 0.02 ${current.hue}))` }}>
          {current.artwork && <img src={current.artwork} alt="" aria-hidden className="pointer-events-none absolute inset-0 -z-10 h-full w-full scale-125 object-cover opacity-30 blur-3xl" />}
          <div className="mx-auto flex w-full max-w-md flex-1 flex-col">
            <div className="grid grid-cols-[2.5rem_minmax(0,1fr)_2.5rem] items-center">
              <button aria-label="Close now playing" onClick={() => setFull(false)} className="flex h-10 w-10 items-center justify-center"><ChevronDown className="h-7 w-7" /></button>
              <div className="min-w-0 text-center">
                <div className="text-xs text-foreground/80">Playing from</div>
                <div className="truncate text-sm font-bold">{current.album}</div>
              </div>
            </div>
            {useYt ? <div className="my-8 aspect-video w-full" aria-hidden /> : (
              <div className="my-8 aspect-square w-full">
                <Cover hue={current.hue} label={current.title} src={current.artwork} />
              </div>
            )}
            <div className="mt-auto min-w-0">
              <div className="truncate text-2xl font-bold">{current.title}</div>
              <div className="truncate text-foreground/70">{current.preview && !useYt && <span className="mr-1 rounded bg-secondary px-1 text-[10px] uppercase">30s</span>}{current.artist}</div>
            </div>
            <input type="range" min={0} max={duration || 0} step={1} value={time} aria-label="Seek position"
              onChange={(e) => seek(Number(e.target.value))}
              className="mt-6 h-1 w-full accent-foreground" />
            <div className="mt-1 flex justify-between text-xs tabular-nums text-foreground/70"><span>{formatTime(time)}</span><span>{formatTime(duration)}</span></div>
            <div className="mt-4 flex items-center justify-between">
              <button aria-label="Shuffle" aria-pressed={shuffle} onClick={() => setShuffle(!shuffle)} className={shuffle ? "text-primary" : "text-foreground/80"}><Shuffle className="h-6 w-6" /></button>
              <button aria-label="Previous" onClick={prev}><SkipBack className="h-9 w-9 fill-current" /></button>
              <button aria-label={playing ? "Pause" : "Play"} onClick={() => setPlaying(!playing)} className="flex h-16 w-16 items-center justify-center rounded-full bg-foreground text-background">
                {playing ? <Pause className="h-7 w-7 fill-current" /> : <Play className="h-7 w-7 fill-current" />}
              </button>
              <button aria-label="Next" onClick={next}><SkipForward className="h-9 w-9 fill-current" /></button>
              <button aria-label="Repeat" aria-pressed={repeat} onClick={() => setRepeat(!repeat)} className={repeat ? "text-primary" : "text-foreground/80"}><Repeat className="h-6 w-6" /></button>
            </div>
          </div>
        </div>
      )}
      <div className={!useYt ? "hidden" : full
          ? "fixed left-1/2 top-24 z-[60] aspect-video w-[min(28rem,calc(100vw-3rem))] -translate-x-1/2 overflow-hidden rounded-md [&_iframe]:h-full [&_iframe]:w-full"
          : "fixed bottom-36 right-3 z-40 aspect-video w-40 overflow-hidden rounded-md shadow-xl md:bottom-24 [&_iframe]:h-full [&_iframe]:w-full"}>
        <div ref={ytHost} />
      </div>
      <nav className="grid grid-cols-4 border-t border-border bg-sidebar md:hidden">
        {([["home", "Home", Home], ["search", "Search", Search], ["library", "Library", Library], ["settings", "Settings", Settings]] as const).map(([id, label, Icon]) => {
          const on = id === "library" ? !!playlist || view === "library" : view === id;
          return (
            <button key={id} onClick={() => setView(id)} aria-label={label} className={`flex flex-col items-center gap-1 py-2 text-[11px] ${on ? "text-primary" : "text-muted-foreground"}`}>
              <Icon className="h-6 w-6" />{label}
            </button>
          );
        })}
      </nav>
    </div>
  );
}

function TrackList({ list, current, playing, onPlay }: { list: Track[]; current: Track | undefined; playing: boolean; onPlay: (i: number) => void }) {
  return (
    <ol>
      {list.map((t, i) => {
        const active = current?.id === t.id;
        return (
          <li key={t.id}>
            <button onClick={() => onPlay(i)} className="grid w-full grid-cols-[2rem_minmax(0,1fr)] items-center gap-4 rounded-md px-3 py-2 text-left hover:bg-accent sm:grid-cols-[2rem_minmax(0,2fr)_minmax(0,1fr)]">
              <span className={`text-sm tabular-nums ${active ? "text-primary" : "text-muted-foreground"}`}>
                {active && playing ? "♪" : i + 1}
              </span>
              <span className="flex min-w-0 items-center gap-3">
                {t.artwork && <img src={t.artwork} alt="" loading="lazy" onError={(e) => { e.currentTarget.style.visibility = "hidden"; }} className="h-10 w-10 shrink-0 rounded object-cover" />}
                <span className="min-w-0">
                <span className={`block truncate font-medium ${active ? "text-primary" : ""}`}>{t.title}</span>
                <span className="block truncate text-sm text-muted-foreground">{t.preview && <span className="mr-1 rounded bg-secondary px-1 text-[10px] uppercase">30s</span>}{t.artist}</span>
                </span>
              </span>
              <span className="hidden truncate text-sm text-muted-foreground sm:block">{t.album}</span>
            </button>
          </li>
        );
      })}
    </ol>
  );
}
