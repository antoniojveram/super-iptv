#!/usr/bin/env python3
"""
Super IPTV demo backend: a tiny Xtream Codes + M3U + XMLTV + HLS server for local testing.

Usage:
    python3 scripts/mock_iptv_server.py --media /tmp/iptv_media --public-base http://10.0.2.2:8765
    # Android emulator: server http://10.0.2.2:8765 · user demo · password demo123
    # M3U playlist:     http://10.0.2.2:8765/list.m3u

It is only a test fixture: no third-party content is included or redistributed.
"""
import argparse
import json
import os
import re
import sys
import urllib.parse
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ARGS = None
MEDIA_ROOT = Path("/tmp/iptv_media")

CHANNELS = [
    {"num": 1, "name": "La 1", "id": 101, "cat": "1", "epg": "la1.es", "logo": "ch101.png", "pattern": "testsrc2"},
    {"num": 2, "name": "La 2", "id": 102, "cat": "1", "epg": "la2.es", "logo": "ch102.png", "pattern": "smptebars"},
    {"num": 3, "name": "Deportes 1", "id": 103, "cat": "2", "epg": "dep1.es", "logo": "ch103.png", "pattern": "rgbtestsrc"},
    {"num": 4, "name": "Cine 24h", "id": 104, "cat": "3", "epg": "cine.es", "logo": "ch104.png", "pattern": "smptehdbars"},
    {"num": 5, "name": "Noticias 24", "id": 105, "cat": "4", "epg": "news.es", "logo": "ch105.png", "pattern": "testsrc"},
    {"num": 6, "name": "Música TV", "id": 106, "cat": "5", "epg": "music.es", "logo": "ch106.png", "pattern": "pal75bars"},
]
LIVE_CATEGORIES = [
    {"category_id": "1", "category_name": "General"},
    {"category_id": "2", "category_name": "Deportes"},
    {"category_id": "3", "category_name": "Cine"},
    {"category_id": "4", "category_name": "Noticias"},
    {"category_id": "5", "category_name": "Música"},
]
MOVIES = [
    {"id": 55, "name": "Matrix", "cat": "10", "poster": "m55.jpg", "rating": "8.7", "year": "1999", "genre": "Ciencia ficción", "duration": 8160, "plot": "Un hacker descubre que la realidad que conoce es una simulación. Deberá elegir entre la comodidad de la ignorancia y la verdad."},
    {"id": 56, "name": "Dune", "cat": "12", "poster": "m56.jpg", "rating": "8.0", "year": "2021", "genre": "Ciencia ficción", "duration": 9300, "plot": "Paul Atreides viaja al planeta más peligroso del universo para asegurar el futuro de su familia y de su pueblo."},
    {"id": 57, "name": "Interstellar", "cat": "12", "poster": "m57.jpg", "rating": "8.7", "year": "2014", "genre": "Ciencia ficción", "duration": 10140, "plot": "Un grupo de exploradores usa un agujero de gusano recién descubierto para superar las limitaciones de los viajes espaciales."},
    {"id": 58, "name": "Origen", "cat": "11", "poster": "m58.jpg", "rating": "8.8", "year": "2010", "genre": "Acción", "duration": 8880, "plot": "Un ladrón que roba secretos desde el subconsciente recibe la misión inversa: implantar una idea en la mente de un objetivo."},
    {"id": 59, "name": "Gladiator", "cat": "11", "poster": "m59.jpg", "rating": "8.5", "year": "2000", "genre": "Acción", "duration": 9300, "plot": "Un general romano traicionado renace como gladiador para vengar la muerte de su familia y la de su emperador."},
    {"id": 60, "name": "Blade Runner", "cat": "12", "poster": "m60.jpg", "rating": "8.1", "year": "1982", "genre": "Ciencia ficción", "duration": 7020, "plot": "Un blade runner debe retirar a cuatro replicantes que han escapado y se esconden en Los Ángeles."},
]
VOD_CATEGORIES = [
    {"category_id": "10", "category_name": "Cine"},
    {"category_id": "11", "category_name": "Acción y aventuras"},
    {"category_id": "12", "category_name": "Ciencia ficción"},
]
SERIES = [
    {"id": 77, "name": "The Bear", "cat": "20", "poster": "s77.jpg", "rating": "8.6", "year": "2022", "genre": "Drama", "plot": "Un chef de alta cocina regresa a Chicago para hacerse cargo del negocio familiar y de un equipo muy peculiar."},
    {"id": 78, "name": "Severance", "cat": "21", "poster": "s78.jpg", "rating": "8.7", "year": "2022", "genre": "Misterio", "plot": "Los empleados de Lumon Industries se someten a un procedimiento que separa sus recuerdos laborales de los personales."},
    {"id": 79, "name": "La Casa de Papel", "cat": "22", "poster": "s79.jpg", "rating": "8.2", "year": "2017", "genre": "Thriller", "plot": "Un hombre misterioso recluta a ocho ladrones para llevar a cabo el mayor atraco de la historia."},
    {"id": 80, "name": "Dark", "cat": "21", "poster": "s80.jpg", "rating": "8.7", "year": "2017", "genre": "Ciencia ficción", "plot": "La desaparición de dos niños en un pueblo alemán revela los secretos y las conexiones ocultas entre cuatro familias."},
]
SERIES_CATEGORIES = [
    {"category_id": "20", "category_name": "Drama"},
    {"category_id": "21", "category_name": "Misterio"},
    {"category_id": "22", "category_name": "Thriller"},
]
EPISODES = {
    77: {
        1: [("901", "Piloto", "Carmy hereda la sandwichería de su hermano y conoce al equipo."), ("902", "Hands", "El equipo intenta mantener el ritmo en una mañana complicada.")],
        2: [("903", "Beef", "La tensión crece en la cocina mientras llegan nuevos clientes."), ("904", "Pop", "Una noche especial pone a prueba a todo el restaurante.")],
    },
    78: {1: [("911", "Good News About Hell", "Mark acepta un puesto en Lumon Industries."), ("912", "Half Loop", "El equipo celebra una incorporación inesperada.")]},
    79: {1: [("921", "Plan París", "El Profesor presenta su plan al equipo."), ("922", "Excavando", "Los rehenes empiezan a conocer a sus captores.")]},
    80: {1: [("931", "Secretos", "Un adolescente desaparece en Winden sin dejar rastro."), ("932", "Mentiras", "Las preguntas sobre el pasado de Ulrich crecen."), ("933", "Pasado y presente", "Jonas descubre una cueva que lo cambia todo.")]},
}
EPG_TITLES = {
    "la1.es": ["Telediario", "España directo", "La hora de la verdad", "Cine de tarde", "Aquí la Tierra", "Informe semanal", "Película de la noche", "Concierto en directo"],
    "la2.es": ["Saber y ganar", "Documental: Grandes viajes", "La 2 Noticias", "Historia de España", "Cultura viva", "Cine clásico", "Mundo natural", "Noche temática"],
    "dep1.es": ["Fútbol en directo", "Previa Champions", "Baloncesto: Liga", "Análisis deportivo", "Tenis: Grand Slam", "Ciclismo en vivo", "Resumen del día", "Motor: Gran Premio"],
    "cine.es": ["Matrix", "Dune", "Interstellar", "Origen", "Gladiator", "Blade Runner", "El Padrino", "Regreso al futuro"],
    "news.es": ["Noticias 24h", "Economía al día", "Mesa de análisis", "Última hora", "El tiempo", "Mundo hoy", "Debate abierto", "Reportajes"],
    "music.es": ["Éxitos del momento", "Top 40", "Clásicos del rock", "Acústico en directo", "Latin hits", "Lista indie", "Noche de conciertos", "Videoclips 90"],
}
EPG_CATS = {"la1.es": "Informativo", "la2.es": "Cultura", "dep1.es": "Deportes", "cine.es": "Cine", "news.es": "Noticias", "music.es": "Música"}


def base_url() -> str:
    return ARGS.public_base.rstrip("/")


def build_xmltv() -> bytes:
    now = datetime.now(timezone.utc)
    start = now.replace(minute=0 if now.minute < 30 else 30, second=0, microsecond=0) - timedelta(hours=3)

    def fmt(dt: datetime) -> str:
        return dt.strftime("%Y%m%d%H%M%S +0000")

    lines = ['<?xml version="1.0" encoding="UTF-8"?>', '<tv generator-info-name="SuperIPTV Demo">']
    for ch in CHANNELS:
        lines.append(f'  <channel id="{ch["epg"]}"><display-name>{ch["name"]}</display-name></channel>')
    for ch in CHANNELS:
        titles = EPG_TITLES[ch["epg"]]
        cat = EPG_CATS[ch["epg"]]
        for i in range(18):
            st = start + timedelta(hours=i)
            en = st + timedelta(hours=1)
            title = titles[(i + ch["num"] * 2) % len(titles)]
            desc = f"{title} en {ch['name']}. Programación de demostración en directo, con todos los detalles del espacio."
            lines.append(
                f'  <programme start="{fmt(st)}" stop="{fmt(en)}" channel="{ch["epg"]}">'
                f'<title lang="es">{title}</title><desc lang="es">{desc}</desc><category>{cat}</category></programme>'
            )
    lines.append('</tv>')
    return ("\n".join(lines) + "\n").encode("utf-8")


def json_bytes(obj) -> bytes:
    return json.dumps(obj, ensure_ascii=False).encode("utf-8")


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "SuperIPTVDemo/1.0"

    def log_message(self, fmt, *args):
        if ARGS.verbose:
            sys.stderr.write("[mock] " + (fmt % args) + "\n")

    # ---- helpers ---------------------------------------------------------
    def send_bytes(self, body: bytes, content_type: str, status: int = 200, head: bool = False, cache: str = "no-cache"):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", cache)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        if not head:
            try:
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError):
                pass

    def send_json(self, obj, status: int = 200, head: bool = False):
        self.send_bytes(json_bytes(obj), "application/json; charset=utf-8", status, head)

    def send_file(self, path: Path, content_type: str | None = None, head: bool = False, cache: str = "no-cache"):
        if not path.is_file():
            self.send_json({"error": "not found", "path": str(path)}, 404, head)
            return
        size = path.stat().st_size
        ctype = content_type or guess_type(path)
        start, end, status = 0, size - 1, 200
        range_header = self.headers.get("Range")
        if range_header:
            m = re.match(r"bytes=(\d*)-(\d*)$", range_header.strip())
            if m:
                if m.group(1):
                    start = int(m.group(1))
                    if m.group(2):
                        end = min(int(m.group(2)), size - 1)
                elif m.group(2):
                    n = int(m.group(2))
                    start = max(0, size - n)
                if start > end or start >= size:
                    self.send_response(416)
                    self.send_header("Content-Range", f"bytes */{size}")
                    self.send_header("Content-Length", "0")
                    self.end_headers()
                    return
                status = 206
        length = end - start + 1
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(length))
        self.send_header("Accept-Ranges", "bytes")
        if status == 206:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.send_header("Cache-Control", cache)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        if head:
            return
        try:
            with path.open("rb") as f:
                f.seek(start)
                remaining = length
                while remaining > 0:
                    chunk = f.read(min(65536, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)
        except (BrokenPipeError, ConnectionResetError):
            pass

    # ---- routing ---------------------------------------------------------
    def do_GET(self):
        self.route(head=False)

    def do_HEAD(self):
        self.route(head=True)

    def route(self, head: bool):
        parsed = urllib.parse.urlparse(self.path)
        path = urllib.parse.unquote(parsed.path)
        qs = urllib.parse.parse_qs(parsed.query)
        try:
            if path == "/player_api.php":
                self.handle_api(qs, head)
            elif path in ("/xmltv.php", "/epg.xml"):
                if path == "/xmltv.php" and not self.credentials_ok(qs):
                    self.send_json({"error": "auth"}, 401, head)
                    return
                self.send_bytes(build_xmltv(), "application/xml; charset=utf-8", 200, head)
            elif path == "/list.m3u":
                self.send_bytes(self.build_m3u().encode("utf-8"), "audio/x-mpegurl; charset=utf-8", 200, head)
            elif path.startswith("/logos/"):
                self.send_file(MEDIA_ROOT / "logos" / Path(path).name, head=head, cache="public, max-age=3600")
            elif path.startswith("/posters/"):
                self.send_file(MEDIA_ROOT / "posters" / Path(path).name, head=head, cache="public, max-age=3600")
            elif path.startswith("/live/"):
                self.handle_live(path, qs, head)
            elif path.startswith("/movie/"):
                self.handle_movie(path, qs, head)
            elif path.startswith("/series/"):
                self.handle_series_stream(path, qs, head)
            elif path == "/":
                self.send_bytes(b"Super IPTV demo server. Try /player_api.php or /list.m3u\n", "text/plain; charset=utf-8", 200, head)
            else:
                self.send_json({"error": "not found"}, 404, head)
        except Exception as exc:  # keep the demo server alive on malformed requests
            sys.stderr.write(f"[mock] error handling {self.path}: {exc}\n")
            try:
                self.send_json({"error": str(exc)}, 500, head)
            except Exception:
                pass

    def credentials_ok(self, qs: dict) -> bool:
        return (qs.get("username", [""])[0] == "demo") and (qs.get("password", [""])[0] == "demo123")

    def handle_api(self, qs: dict, head: bool):
        if not self.credentials_ok(qs):
            self.send_json({"user_info": {"auth": 0, "status": "Disabled", "message": "Usuario o contraseña incorrectos"}}, 200, head)
            return
        action = qs.get("action", [None])[0]
        base = base_url()
        now = int(datetime.now(timezone.utc).timestamp())
        if action is None:
            self.send_json({
                "user_info": {
                    "username": "demo", "password": "demo123", "message": "Bienvenido a Super IPTV Demo", "auth": 1,
                    "status": "Active", "exp_date": "1893456000", "is_trial": "0", "active_cons": "1",
                    "created_at": "1700000000", "max_connections": "2", "allowed_output_formats": ["m3u8", "ts"],
                },
                "server_info": {"url": "10.0.2.2", "port": str(ARGS.port), "https_port": "", "server_protocol": "http", "timezone": "Europe/Madrid", "timestamp_now": now},
            }, head=head)
            return
        if action == "get_live_categories":
            self.send_json(LIVE_CATEGORIES, head=head)
        elif action == "get_live_streams":
            self.send_json([
                {
                    "num": ch["num"], "name": ch["name"], "stream_type": "live", "stream_id": ch["id"],
                    "stream_icon": f"{base}/logos/{ch['logo']}", "epg_channel_id": ch["epg"], "added": "1700000000",
                    "category_id": ch["cat"], "custom_sid": "", "tv_archive": 0, "direct_source": "",
                    "tv_archive_duration": 0,
                }
                for ch in CHANNELS
            ], head=head)
        elif action == "get_vod_categories":
            self.send_json(VOD_CATEGORIES, head=head)
        elif action == "get_vod_streams":
            self.send_json([
                {
                    "num": i + 1, "name": m["name"], "stream_type": "movie", "stream_id": m["id"],
                    "stream_icon": f"{base}/posters/{m['poster']}", "rating": m["rating"], "rating_5based": round(float(m["rating"]) / 2, 1),
                    "added": "1700000000", "category_id": m["cat"], "container_extension": "mp4", "custom_sid": "",
                    "direct_source": "", "year": m["year"], "genre": m["genre"], "plot": m["plot"],
                }
                for i, m in enumerate(MOVIES)
            ], head=head)
        elif action == "get_series_categories":
            self.send_json(SERIES_CATEGORIES, head=head)
        elif action == "get_series":
            self.send_json([
                {
                    "num": i + 1, "name": s["name"], "series_id": s["id"], "cover": f"{base}/posters/{s['poster']}",
                    "plot": s["plot"], "cast": "", "director": "", "genre": s["genre"], "releaseDate": f"{s['year']}-01-01",
                    "rating": s["rating"], "category_id": s["cat"], "added": "1700000000",
                }
                for i, s in enumerate(SERIES)
            ], head=head)
        elif action == "get_series_info":
            sid = int(qs.get("series_id", ["0"])[0] or 0)
            show = next((s for s in SERIES if s["id"] == sid), None)
            if not show:
                self.send_json({"episodes": {}}, head=head)
                return
            seasons = sorted(EPISODES.get(sid, {}).keys())
            episodes = {}
            for season in seasons:
                eps = []
                for idx, (eid, title, plot) in enumerate(EPISODES[sid][season], start=1):
                    eps.append({
                        "id": eid, "episode_num": idx, "title": title, "container_extension": "mp4", "season": season,
                        "added": "1700000000", "custom_sid": "", "direct_source": "",
                        "info": {"plot": plot, "duration_secs": 600, "duration": "00:10:00", "movie_image": f"{base}/posters/{show['poster']}", "rating": show["rating"]},
                    })
                episodes[str(season)] = eps
            self.send_json({
                "seasons": [{"season_number": s, "name": f"Temporada {s}", "cover": f"{base}/posters/{show['poster']}"} for s in seasons],
                "info": {"name": show["name"], "plot": show["plot"], "genre": show["genre"]},
                "episodes": episodes,
            }, head=head)
        elif action == "get_vod_info":
            vid = int(qs.get("vod_id", ["0"])[0] or 0)
            movie = next((m for m in MOVIES if m["id"] == vid), None)
            if not movie:
                self.send_json({"info": {}, "movie_data": {}}, head=head)
                return
            self.send_json({
                "info": {
                    "plot": movie["plot"], "genre": movie["genre"], "duration_secs": movie["duration"],
                    "releaseDate": f"{movie['year']}-01-01", "rating": movie["rating"],
                    "movie_image": f"{base}/posters/{movie['poster']}",
                },
                "movie_data": {"stream_id": movie["id"], "name": movie["name"], "container_extension": "mp4"},
            }, head=head)
        else:
            self.send_json({"error": f"unsupported action {action}"}, 404, head)

    def handle_live(self, path: str, qs: dict, head: bool):
        parts = [p for p in path.split("/") if p]
        if len(parts) < 4:
            self.send_json({"error": "bad live url"}, 404, head)
            return
        if not (parts[1] == "demo" and parts[2] == "demo123"):
            self.send_json({"error": "auth"}, 401, head)
            return
        fname = parts[3]
        # Channel 102 intentionally fails on .m3u8 so the app's automatic .ts fallback can be verified.
        if fname == "102.m3u8":
            self.send_json({"error": "hls not available for this channel"}, 404, head)
            return
        if fname == "102.ts":
            self.send_file(MEDIA_ROOT / "live" / "c102.ts", "video/mp2t", head)
            return
        m = re.match(r"(\d+)\.(m3u8|ts)$", fname)
        if m:
            cid, ext = m.group(1), m.group(2)
            if ext == "m3u8":
                self.send_file(MEDIA_ROOT / "live" / f"c{cid}.m3u8", "application/vnd.apple.mpegurl", head)
                return
            target = MEDIA_ROOT / "live" / f"c{cid}.ts"
            if target.is_file():
                self.send_file(target, "video/mp2t", head)
                return
            # Xtream often exposes the first HLS segment as id.ts; map to the first segment.
            seg = MEDIA_ROOT / "live" / f"c{cid}_000.ts"
            self.send_file(seg if seg.is_file() else MEDIA_ROOT / "live" / "c102.ts", "video/mp2t", head)
            return
        if fname.startswith("c") and fname.endswith(".ts"):
            self.send_file(MEDIA_ROOT / "live" / Path(fname).name, "video/mp2t", head)
            return
        self.send_json({"error": "live resource not found"}, 404, head)

    def handle_movie(self, path: str, qs: dict, head: bool):
        parts = [p for p in path.split("/") if p]
        if len(parts) < 4 or parts[1] != "demo" or parts[2] != "demo123":
            self.send_json({"error": "auth"}, 401, head)
            return
        m = re.match(r"(\d+)\.", parts[3])
        mid = int(m.group(1)) if m else 55
        fname = "movie_56.mp4" if mid == 56 else "movie_55.mp4"
        self.send_file(MEDIA_ROOT / "movies" / fname, "video/mp4", head)

    def handle_series_stream(self, path: str, qs: dict, head: bool):
        parts = [p for p in path.split("/") if p]
        if len(parts) < 4 or parts[1] != "demo" or parts[2] != "demo123":
            self.send_json({"error": "auth"}, 401, head)
            return
        self.send_file(MEDIA_ROOT / "series" / "episode.mp4", "video/mp4", head)

    def build_m3u(self) -> str:
        base = base_url()
        lines = [f'#EXTM3U url-tvg="{base}/epg.xml"']
        for ch in CHANNELS:
            lines.append(
                f'#EXTINF:-1 tvg-id="{ch["epg"]}" tvg-chno="{ch["num"]}" tvg-logo="{base}/logos/{ch["logo"]}" '
                f'group-title="{next(c["category_name"] for c in LIVE_CATEGORIES if c["category_id"] == ch["cat"])}",{ch["name"]}'
            )
            if ch["id"] == 102:
                lines.append(f"{base}/live/demo/demo123/102.m3u8")
            else:
                lines.append(f"{base}/live/demo/demo123/{ch['id']}.m3u8")
        for m in MOVIES[:3]:
            lines.append(
                f'#EXTINF:-1 tvg-logo="{base}/posters/{m["poster"]}" group-title="Cine",{m["name"]}'
            )
            lines.append(f"{base}/movie/demo/demo123/{m['id']}.mp4")
        return "\n".join(lines) + "\n"


def guess_type(path: Path) -> str:
    ext = path.suffix.lower()
    return {
        ".m3u8": "application/vnd.apple.mpegurl",
        ".ts": "video/mp2t",
        ".mp4": "video/mp4",
        ".png": "image/png",
        ".jpg": "image/jpeg",
        ".jpeg": "image/jpeg",
        ".xml": "application/xml; charset=utf-8",
    }.get(ext, "application/octet-stream")


def main():
    global ARGS, MEDIA_ROOT
    parser = argparse.ArgumentParser(description="Super IPTV demo backend")
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--media", default="/tmp/iptv_media")
    parser.add_argument("--public-base", default=None, help="Base URL reachable from the client (default http://127.0.0.1:<port>)")
    parser.add_argument("--verbose", action="store_true")
    ARGS = parser.parse_args()
    if not ARGS.public_base:
        ARGS.public_base = f"http://127.0.0.1:{ARGS.port}"
    MEDIA_ROOT = Path(ARGS.media)
    if not (MEDIA_ROOT / "live" / "c101.m3u8").exists():
        sys.stderr.write(f"warning: demo media not found in {MEDIA_ROOT}; run scripts/generate_demo_media.sh first\n")
    httpd = ThreadingHTTPServer((ARGS.host, ARGS.port), Handler)
    httpd.daemon_threads = True
    print(f"Super IPTV demo backend on http://{ARGS.host}:{ARGS.port} (public base {ARGS.public_base})")
    print("Xtream login: server http://10.0.2.2:%d  user demo  password demo123" % ARGS.port)
    print(f"M3U playlist: {ARGS.public_base}/list.m3u")
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        httpd.server_close()


if __name__ == "__main__":
    main()
