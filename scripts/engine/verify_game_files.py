#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
verify_game_files.py — verificador LOCAL de la carpeta del juego GTA IV (Xbox 360).

- 100 % local: no abre sockets, no sube nada, no toca los archivos (solo lectura).
- Comprueba la estructura GDFX que exige el pipeline del motor
  (docs/engine/PIPELINE_MOTOR_LOCAL.md §3b):
    default.xex + common.rpf + xbox360.rpf + audio.rpf + common/ + xbox360/
- Sobre default.xex hace comprobaciones INDICATIVAS de cabecera XEX2
  (magic, Title ID 545407F2, Media ID 6AC07221). Son pistas, no certificación:
  la validación definitiva la hace el build del motor (tools/build-android.sh).

Uso:
    python3 verify_game_files.py --game-dir "/ruta/a/la/carpeta/del/juego"
    python3 verify_game_files.py --xex "/ruta/default.xex"   # solo el ejecutable

Códigos de salida: 0 = estructura mínima completa; 2 = faltan elementos; 3 = error de uso.
"""

import argparse
import os
import sys

TITLE_ID_GTA4 = bytes.fromhex("545407F2")   # GTA IV (LibertyRecomp/LibertyDroid)
TITLE_ID_EFLC = bytes.fromhex("545407F2")   # mismo Title ID, distinto Media ID
MEDIA_ID_GTA4 = bytes.fromhex("6AC07221")   # ISO USA GTA IV original
MEDIA_ID_EFLC = bytes.fromhex("06759F9C")   # ISO USA Episodes from Liberty City
SCAN_WINDOW = 64 * 1024                     # primeros 64 KB de la cabecera XEX2

REQUIRED_FILES = ["default.xex", "common.rpf", "xbox360.rpf", "audio.rpf"]
REQUIRED_DIRS = ["common", "xbox360"]

PASS, FAIL, INFO = "[OK]  ", "[FALTA]", "[INFO]"


def fmt_size(n: int) -> str:
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.1f} {unit}" if unit != "B" else f"{n} B"
        n /= 1024.0
    return f"{n:.1f} GB"


def check_xex(path: str) -> bool:
    """Comprobaciones indicativas del XEX2. Devuelve True si el archivo existe."""
    if not os.path.isfile(path):
        print(f"{FAIL} default.xex no encontrado en: {path}")
        return False
    size = os.path.getsize(path)
    print(f"{INFO} default.xex presente: {fmt_size(size)} ({size:,} bytes)")

    with open(path, "rb") as f:
        head = f.read(SCAN_WINDOW)

    if head[:4] == b"XEX2":
        print(f"{PASS} magic XEX2 en offset 0 (cabecera Xbox 360 válida)")
    else:
        print(f"{FAIL} magic esperado 'XEX2', encontrado {head[:4]!r} — "
              f"este archivo no es un ejecutable XEX2 de Xbox 360")

    if TITLE_ID_GTA4 in head:
        print(f"{PASS} Title ID 545407F2 presente en la cabecera (GTA IV / EFLC)")
    else:
        print(f"{INFO} Title ID 545407F2 NO visible en los primeros {SCAN_WINDOW // 1024} KB "
              f"(indicativo; comprobar con xex_info.py de 360tools)")

    if MEDIA_ID_GTA4 in head:
        print(f"{PASS} Media ID 6AC07221 presente — coincide con la ISO USA original exigida por el motor")
    elif MEDIA_ID_EFLC in head:
        print(f"{INFO} Media ID 06759F9C detectado — es EFLC, no el GTA IV base que exige libgta4iv.so")
    else:
        print(f"{INFO} Media ID 6AC07221 NO visible (indicativo). "
              f"Si tu disco es una reimpresión 'Classics', el motor (XEX v5) puede rechazarlo")

    if size < 1024 * 1024:
        print(f"{FAIL} tamaño sospechosamente pequeño (<1 MB): extracción dañada o parcial")
    return True


def main() -> int:
    ap = argparse.ArgumentParser(description="Verificador local de la carpeta del juego GTA IV X360 (solo lectura, sin red)")
    ap.add_argument("--game-dir", help="carpeta extraída del disco (estructura GDFX)")
    ap.add_argument("--xex", help="ruta directa a un default.xex (opcional)")
    args = ap.parse_args()

    if not args.game_dir and not args.xex:
        ap.print_help()
        return 3

    missing = []

    if args.xex:
        check_xex(args.xex)
        print("\n[Solo se inspeccionó el XEX; para validar la carpeta completa usa --game-dir]")
        return 0

    game_dir = os.path.abspath(args.game_dir)
    print(f"Inspección (solo lectura) de: {game_dir}\n")

    if not os.path.isdir(game_dir):
        print(f"{FAIL} la carpeta no existe")
        return 2

    entries = sorted(os.listdir(game_dir))
    total = 0
    for name in REQUIRED_FILES:
        p = os.path.join(game_dir, name)
        if os.path.isfile(p):
            s = os.path.getsize(p)
            total += s
            print(f"{PASS} {name} — {fmt_size(s)}")
        else:
            print(f"{FAIL} {name} — no presente")
            missing.append(name)

    for name in REQUIRED_DIRS:
        p = os.path.join(game_dir, name)
        if os.path.isdir(p):
            count = sum(len(files) for _, _, files in os.walk(p))
            subdir_total = sum(os.path.getsize(os.path.join(r, f)) for r, _, fs in os.walk(p) for f in fs)
            total += subdir_total
            print(f"{PASS} {name}/ — {count} archivos, {fmt_size(subdir_total)}")
        else:
            print(f"{FAIL} {name}/ — directorio no presente")
            missing.append(name)

    extra = [e for e in entries if e not in REQUIRED_FILES and e not in REQUIRED_DIRS]
    if extra:
        print(f"\n{INFO} entradas adicionales en la carpeta ({len(extra)}): " + ", ".join(extra[:20]) +
              ("…" if len(extra) > 20 else ""))

    xex_path = os.path.join(game_dir, "default.xex")
    if os.path.isfile(xex_path):
        print()
        check_xex(xex_path)

    print(f"\nTotal material identificado (requisitos R-1..R-6): {fmt_size(total)}")
    if missing:
        print(f"\nRESULTADO: INCOMPLETO — faltan: {', '.join(missing)}")
        print("Si la carpeta vino de una extracción parcial (GOD/SVOD), re-extrae el disco completo")
        print("con extract_iso.py (360tools) o extract-xiso: el disco GTA IV USA es XGD2.")
        return 2

    print("\nRESULTADO: estructura mínima completa (R-1..R-6). "
          "Nota: esto prueba la estructura, no la suficiencia del runtime — "
          "esa validación final la hace el motor en dispositivo (etapa C-5, PENDIENTE).")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        sys.exit(130)
