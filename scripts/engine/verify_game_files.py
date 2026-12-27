#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
verify_game_files.py — verificador LOCAL de la carpeta del juego GTA IV (Xbox 360).

- 100 % local: no abre sockets, no sube nada, solo lectura.
- Estructura GDFX fuente que exige el instalador del motor LibertyDroid
  (exactamente un default.xex: gta4_installer.cpp:611-613; los tres RPF:
  gta4_rpf_extractor.cpp:564-576; carpetas sueltas copiadas vía CopyTree:1044).
- default.xex se valida con parseo ESTRUCTURAL real (xex_inspect.py), réplica
  1:1 de ParseGameXex/ClassifyGameSourceMetadata del motor — no búsqueda de bytes.
- default.xexp (TU v8) se valida contra el XEX base si está presente
  (ValidatePatch: gta4_installer.cpp:330-358). El motor EXIGE este TU para
  instalar ("The supported retail 1.00 source requires the GTA IV v8 title
  update", gta4_installer.cpp:958).

Códigos de salida: 0 = fuente válida e inspección exitosa · 2 = inválido/faltante
(un XEX inválido NUNCA es éxito) · 3 = uso incorrecto.
"""

import argparse
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import xex_inspect as xi  # noqa: E402

REQUIRED_FILES = ["default.xex", "common.rpf", "xbox360.rpf", "audio.rpf"]
REQUIRED_DIRS = ["common", "xbox360"]
# Exigido además por el instalador del motor (no forma parte del disco):
INSTALL_EXTRA = "default.xexp"

PASS, FAIL, INFO, WARN = "[OK]    ", "[FALTA] ", "[INFO]  ", "[PEND]  "


def fmt_size(n: float) -> str:
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.1f} {unit}" if unit != "B" else f"{int(n)} B"
        n /= 1024.0
    return f"{n:.1f} GB"


def dir_stats(path: str):
    count = 0
    total = 0
    for root, _, files in os.walk(path):
        for name in files:
            count += 1
            try:
                total += os.path.getsize(os.path.join(root, name))
            except OSError:
                pass
    return count, total


def main() -> int:
    ap = argparse.ArgumentParser(
        description="Verificador local de la carpeta del juego GTA IV X360 (solo lectura, sin red)")
    ap.add_argument("--game-dir", help="carpeta extraída del disco (estructura GDFX)")
    ap.add_argument("--xex", help="ruta directa a un default.xex (opcional)")
    args = ap.parse_args()

    if not args.game_dir and not args.xex:
        ap.print_help()
        return 3

    failures = []

    if args.xex:
        return inspect_xex(args.xex, failures)

    game_dir = os.path.abspath(args.game_dir)
    print(f"Inspección (solo lectura) de: {game_dir}\n")
    if not os.path.isdir(game_dir):
        print(f"{FAIL} la carpeta no existe")
        return 2

    # --- Estructura fuente GDFX (los seis elementos) ---
    total = 0
    entries = sorted(os.listdir(game_dir))
    for name in REQUIRED_FILES:
        p = os.path.join(game_dir, name)
        if os.path.isfile(p):
            size = os.path.getsize(p)
            total += size
            print(f"{PASS} {name} — {fmt_size(size)}")
        else:
            print(f"{FAIL} {name} — no presente")
            failures.append(name)
    for name in REQUIRED_DIRS:
        p = os.path.join(game_dir, name)
        if os.path.isdir(p):
            count, size = dir_stats(p)
            total += size
            print(f"{PASS} {name}/ — {count} archivos, {fmt_size(size)}")
        else:
            print(f"{FAIL} {name}/ — directorio no presente")
            failures.append(name)

    extra = [e for e in entries if e not in REQUIRED_FILES and e not in REQUIRED_DIRS]
    if extra:
        shown = ", ".join(extra[:20]) + ("…" if len(extra) > 20 else "")
        print(f"\n{INFO} entradas adicionales en la carpeta ({len(extra)}): {shown}")

    # --- XEX: inspección estructural real (réplica del motor) ---
    print("\n--- default.xex (inspección estructural XEX2) ---")
    xex_path = os.path.join(game_dir, "default.xex")
    if not os.path.isfile(xex_path):
        print(f"{FAIL} default.xex no presente — nada que validar")
        return 2
    failures.extend([])
    rc = inspect_xex(xex_path, failures)
    if rc != 0:
        return 2  # un XEX inválido NUNCA es una inspección exitosa

    # --- TU v8 (default.xexp): exigido por el instalador del motor para instalar ---
    print("\n--- Title update v8 (exigido por el instalador del motor; no viene del disco) ---")
    xexp_path = os.path.join(game_dir, INSTALL_EXTRA)
    if os.path.isfile(xexp_path):
        with open(xexp_path, "rb") as f:
            patch_bytes = f.read()
        with open(xex_path, "rb") as f:
            base_bytes = f.read()
        base_info = xi.parse_xex(base_bytes)
        patch_info = xi.parse_xex(patch_bytes)
        if "error" not in base_info and "error" not in patch_info:
            rsa_off = base_info["security_offset"] + xi.RSA_OFFSET
            base_info["security"]["_rsa_bytes"] = base_bytes[rsa_off:rsa_off + xi.RSA_SIZE]
            pair = xi.validate_patch_pair(base_info, patch_info, patch_bytes)
            if pair["ok"]:
                print(f"{PASS} default.xexp — XEXP v8 válido para este XEX base "
                      f"(flags delta, target {xi.fmt_version(xi.REQUIRED_TARGET_VERSION)}, "
                      f"digest de firma enlazado, SHA-256 oficial)")
            else:
                print(f"{FAIL} default.xexp — {pair['reason']}")
                failures.append("default.xexp no es el TU v8 oficial para este XEX")
        else:
            print(f"{FAIL} default.xexp — cabecera inválida: "
                  f"{base_info.get('error') or patch_info.get('error')}")
            failures.append("default.xexp inválido")
    else:
        print(f"{WARN} default.xexp NO presente en la carpeta — el instalador del motor lo EXIGE "
              f"(gta4_installer.cpp:958: requiere el title update v8 de GTA IV).")
        print(f"{WARN} Consíguelo localmente (paquete STFS del TU de tu consola o archivo "
              f"default.xexp crudo) y colócalo junto a default.xex. No invalida tu extracción del disco.")

    upd = os.path.join(game_dir, "update")
    if os.path.isdir(upd):
        count, size = dir_stats(upd)
        print(f"{INFO} update/ presente — {count} archivos, {fmt_size(size)} (payload del TU en paquete STFS)")

    print(f"\nMaterial fuente identificado (R-1..R-6): {fmt_size(total)}")
    if failures:
        print(f"\nRESULTADO: INVÁLIDO/INCOMPLETO — fallos: {', '.join(failures)}")
        if any(f in REQUIRED_FILES + REQUIRED_DIRS for f in failures):
            print("Re-extrae el disco completo con extract_iso.py (360tools) o extract-xiso "
                  "(GTA IV USA = XGD2) si faltan elementos de la estructura GDFX.")
        return 2

    print("\nRESULTADO: FUENTE VÁLIDA — estructura GDFX completa y default.xex aceptado por la "
          "validación del motor.")
    print("Siguiente requisito (fuera de la carpeta): el TU v8 (default.xexp) para que el "
          "instalador del motor complete el staging en el dispositivo.")
    return 0


def inspect_xex(xex_path: str, failures) -> int:
    try:
        with open(xex_path, "rb") as f:
            data = f.read()
    except OSError as exc:
        print(f"{FAIL} no se puede leer {xex_path}: {exc}")
        failures.append("default.xex ilegible")
        return 2
    info = xi.parse_xex(data)
    verdict = xi.classify(info, xxh3_digest=xi.xxh3_64(data))
    xi.print_report(info, verdict, xex_path)
    if verdict["status"] in ("supported", "supported-pending-digest"):
        return 0
    failures.append(f"default.xex rechazado ({verdict['status']})")
    return 2


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        sys.exit(130)
