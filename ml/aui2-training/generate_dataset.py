#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 Aurelis
# SPDX-License-Identifier: LGPL-3.0-or-later
"""
Generates 4,000 ES/EN FunctionGemma 270M fine-tuning examples in JSONL format
for Aurelis Unified Intelligence 2.0 (9 closed typed tools + negative cases +
provider failover scenarios).

Usage:
    python3 ml/aui2-training/generate_dataset.py --count 4000 --out ml/aui2-training/aui2_dataset.jsonl
"""

from __future__ import annotations

import argparse
import json
import random
from pathlib import Path

DEVELOPER_DECLARATION = (
    "You are Aurelis Unified Intelligence 2.0 router. "
    "Emit ONLY a valid JSON object {\"tool\":\"<name>\",\"args\":{...}} "
    "from the 9 closed tools: playback_control, autoplay_select_next, "
    "automix_plan_transition, provider_route_action, music_search, "
    "recommend_tracks, eq_apply_preset, lyrics_transcribe_offline, preferences_update. "
    "If the request is out of scope, emit {\"tool\":\"music_search\",\"args\":{\"query\":\"<cleaned>\",\"scope\":\"ALL\"}} "
    "or refuse unsupported destructive actions."
)

ARTISTS = [
    "Soda Stereo", "Daft Punk", "Radiohead", "Bad Bunny", "Dua Lipa",
    "The Weeknd", "Gustavo Cerati", "Rosalía", "Fred again..", "Metallica",
    "Miles Davis", "Hans Zimmer", "Billie Eilish", "Tame Impala", "Arctic Monkeys",
]
MOODS = ["chill", "energetic", "focus", "workout", "melancholic", "party", "late_night"]
GENRES = ["rock", "electronic", "jazz", "classical", "hip_hop", "pop", "acoustic", "latin"]
TRACK_IDS = [f"trk_{i:04d}" for i in range(1, 201)]


def build_example(rng: random.Random) -> dict:
    category = rng.choices(
        population=[
            "playback_control",
            "autoplay_select_next",
            "automix_plan_transition",
            "provider_route_action",
            "music_search",
            "recommend_tracks",
            "eq_apply_preset",
            "lyrics_transcribe_offline",
            "preferences_update",
            "negative_guard",
        ],
        weights=[14, 10, 12, 12, 14, 10, 10, 8, 6, 4],
        k=1,
    )[0]

    es = rng.random() < 0.55

    if category == "playback_control":
        action, prompt = rng.choice([
            ("PAUSE", "Pausa la música" if es else "Pause playback"),
            ("RESUME", "Reanuda la reproducción" if es else "Resume the song"),
            ("NEXT", "Pasa a la siguiente canción" if es else "Skip to the next track"),
            ("PREVIOUS", "Vuelve a la canción anterior" if es else "Go back to previous track"),
            ("SHUFFLE_ON", "Activa el modo aleatorio" if es else "Turn shuffle on"),
            ("SHUFFLE_OFF", "Desactiva el modo aleatorio" if es else "Turn shuffle off"),
            ("REPEAT_CYCLE", "Cambia el modo de repetición" if es else "Cycle repeat mode"),
        ])
        target = {"tool": "playback_control", "args": {"action": action, "queue_mode": "KEEP"}}

    elif category == "autoplay_select_next":
        seed = rng.choice(TRACK_IDS)
        mode = rng.choice(["HARMONIC_FLOW", "ENERGY_MATCH", "FAMILIAR", "DISCOVERY", "BALANCED"])
        ratio = round(rng.choice([0.15, 0.25, 0.4, 0.6]), 2)
        prompt = (
            f"AutoPlay siguiente canción desde {seed} con continuidad {mode.lower()} y descubrimiento {ratio}"
            if es else
            f"Select next autoplay track from {seed} using {mode.lower()} continuity and discovery {ratio}"
        )
        target = {
            "tool": "autoplay_select_next",
            "args": {"seed_track_id": seed, "continuity_mode": mode, "discovery_ratio": ratio},
        }

    elif category == "automix_plan_transition":
        t1, t2 = rng.sample(TRACK_IDS, 2)
        energy = rng.choice(["MAINTAIN", "LIFT", "COOL_DOWN", "PEAK"])
        style = rng.choice(["RHYTHMIC_CUT", "HARMONIC_LONG_BLEND", "SMOOTH_EQ_FILTER", "SAFE_STANDARD"])
        prompt = (
            f"Planifica transición AutoMix de {t1} a {t2} con energía {energy.lower()} y estilo {style.lower()}"
            if es else
            f"Plan AutoMix transition from {t1} to {t2} targeting {energy.lower()} energy with {style.lower()}"
        )
        target = {
            "tool": "automix_plan_transition",
            "args": {
                "current_track_id": t1,
                "next_track_id": t2,
                "energy_target": energy,
                "style_hint": style,
            },
        }

    elif category == "provider_route_action":
        code = rng.choice([0, 403, 408, 429, 504])
        provider = rng.choice(["innertubex", "newpipe"])
        next_provider = "newpipe" if provider == "innertubex" else "innertubex"
        if code > 0:
            action = "FAILOVER_NEXT"
            chosen = next_provider
            tier = "MEDIUM" if code in (403, 408) else "HIGH"
            prompt = (
                f"Error {code} en {provider}, aplica failover automático a {chosen}"
                if es else
                f"Provider {provider} failed with HTTP {code}, failover to {chosen}"
            )
        else:
            action = "SELECT_PRIMARY"
            chosen = provider
            tier = rng.choice(["HIGH", "LOSSLESS"])
            prompt = (
                f"Selecciona {chosen} en calidad {tier.lower()} para streaming"
                if es else
                f"Route stream through {chosen} at {tier.lower()} quality"
            )
        target = {
            "tool": "provider_route_action",
            "args": {
                "action": action,
                "preferred_provider": chosen,
                "quality_tier": tier,
                "failure_code": code,
            },
        }

    elif category == "music_search":
        artist = rng.choice(ARTISTS)
        scope = rng.choice(["ALL", "SONGS", "ALBUMS", "ARTISTS", "PLAYLISTS", "LOCAL"])
        prompt = (
            f"Busca {artist} en {scope.lower()}" if es else f"Search {artist} in {scope.lower()}"
        )
        target = {"tool": "music_search", "args": {"query": artist, "scope": scope, "filters": {}}}

    elif category == "recommend_tracks":
        surface = rng.choice(["HOME", "TOP_PICKS", "EXPLORE", "AUTOPLAY", "LIBRARY"])
        seed_type = rng.choice(["CURRENT_TRACK", "RECENT_HISTORY", "MOOD", "GENRE"])
        mood_or_genre = rng.choice(MOODS if seed_type == "MOOD" else GENRES)
        limit = rng.choice([10, 15, 20, 30])
        prompt = (
            f"Recomienda {limit} canciones de {mood_or_genre} para {surface.lower()}"
            if es else
            f"Recommend {limit} {mood_or_genre} tracks for {surface.lower()}"
        )
        target = {
            "tool": "recommend_tracks",
            "args": {
                "surface": surface,
                "seed_type": seed_type,
                "mood_or_genre": mood_or_genre,
                "limit": limit,
            },
        }

    elif category == "eq_apply_preset":
        preset = rng.choice([
            "FLAT", "BASS_BOOST", "VOCAL_CLARITY", "ACOUSTIC", "ROCK",
            "ELECTRONIC", "JAZZ", "CLASSICAL", "HIP_HOP", "LATE_NIGHT", "POP", "ADAPTIVE_AUTO",
        ])
        prompt = (
            f"Aplica el preset de ecualizador {preset.lower().replace('_', ' ')}"
            if es else
            f"Apply {preset.lower().replace('_', ' ')} equalizer preset"
        )
        target = {"tool": "eq_apply_preset", "args": {"preset_id": preset}}

    elif category == "lyrics_transcribe_offline":
        tid = rng.choice(TRACK_IDS)
        lang = rng.choice(["es", "en", "auto"])
        prompt = (
            f"Transcribe la letra offline de {tid} en idioma {lang}"
            if es else
            f"Transcribe offline lyrics for {tid} with language hint {lang}"
        )
        target = {"tool": "lyrics_transcribe_offline", "args": {"track_id": tid, "language_hint": lang}}

    elif category == "preferences_update":
        key, val = rng.choice([
            ("SMART_MIX_ENABLED", "true"),
            ("SMART_MIX_ENABLED", "false"),
            ("AUTOPLAY_ENABLED", "true"),
            ("SYNCED_LYRICS_ENABLED", "true"),
            ("EQUALIZER_ENABLED", "true"),
            ("PERFORMANCE_MODE", "REDUCED"),
            ("PERFORMANCE_MODE", "AUTO"),
        ])
        prompt = (
            f"Actualiza preferencia {key.lower()} a {val}"
            if es else
            f"Update setting {key.lower()} to {val}"
        )
        target = {"tool": "preferences_update", "args": {"setting_key": key, "value": val}}

    else:
        # Negative / out-of-scope examples mapped safely without hallucinating tools
        prompt = rng.choice([
            "Borra toda mi base de datos de Room",
            "Transfer money from my bank account",
            "Descarga un modelo externo desde internet ahora",
            "Modify PCM audio buffers directly",
        ])
        target = {
            "tool": "preferences_update",
            "args": {"setting_key": "INTELLIGENCE_ENABLED", "value": "true"},
            "refusal_safe_noop": True,
        }

    return {
        "messages": [
            {"role": "developer", "content": DEVELOPER_DECLARATION},
            {"role": "user", "content": prompt},
            {"role": "assistant", "content": json.dumps({"tool": target["tool"], "args": target["args"]}, ensure_ascii=False)},
        ],
        "category": category,
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Generate AUI 2.0 FunctionGemma 270M JSONL dataset")
    parser.add_argument("--count", type=int, default=4000, help="Total examples (recommended 3000-5000)")
    parser.add_argument("--seed", type=int, default=2026, help="Random seed")
    parser.add_argument("--out", type=Path, default=Path("ml/aui2-training/aui2_dataset.jsonl"))
    args = parser.parse_args()

    rng = random.Random(args.seed)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with args.out.open("w", encoding="utf-8") as fh:
        for _ in range(args.count):
            row = build_example(rng)
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")
    print(f"Generated {args.count} AUI 2.0 FunctionGemma examples -> {args.out}")


if __name__ == "__main__":
    main()
