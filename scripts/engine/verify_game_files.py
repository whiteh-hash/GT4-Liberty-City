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
- Cabeceras RPF2 de los tres archivos (magic 0x32465052 "RPF2", TOC en 0x800,
  entry_count/toc_size acotados, flag encrypted) — gta4_rpf_extractor.cpp:27-37,
  151-192. Detecta truncado/corrupción SIN la clave AES.
- Title Update v8 (exigido para instalar: gta4_installer.cpp:958): acepta
  (a) default.xexp crudo junto a default.xex (PrepareUpdateSource:645-649) o
  (b) el paquete STFS oficial (--tu), que el motor monta y de donde extrae
  exactamente un default.xexp (PrepareUpdateSource:651-663). El XEXP extraído
  se valida con ValidatePatch réplica (flags delta, target 0.0.8.5, SHA-256
  480aee5e…, digest de firma del base). Si el TU8 no existe, se reporta
  [PEND] — NUNCA se marca como instalado.

Códigos de salida: 0 = fuente válida e inspección exitosa · 2 = inválido/faltante
(un XEX inválido NUNCA es éxito) · 3 = uso incorrecto · selftest: 0/1.
"""

import argparse
import hashlib
import os
import struct
import subprocess
import sys
import tempfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import xex_inspect as xi  # noqa: E402

REQUIRED_FILES = ["default.xex", "common.rpf", "xbox360.rpf", "audio.rpf"]
REQUIRED_DIRS = ["common", "xbox360"]
# Exigido además por el instalador del motor (no forma parte del disco):
INSTALL_EXTRA = "default.xexp"

# --- RPF2 (gta4_rpf_extractor.cpp:27-37, 151-192; ReadU32 es little-endian :67-71) ---
RPF2_MAGIC = 0x32465052          # bytes 52 46 50 32 = "RPF2"
RPF2_TOC_OFFSET = 0x800          # kTocOffset
RPF2_ENTRY_SIZE = 16             # kEntrySize
RPF2_MAX_ENTRIES = 1000000       # kMaximumEntryCount

# --- TU8 oficial USA (Media ID 6AC07221), referencia conocida-buena publicada por
# el proyecto upstream LibertyRecomp (README "Game files required") ---
TU8_PACKAGE_NAME = "TU_1A581VI_000000K000000.0000000000205"
TU8_PACKAGE_SIZE = 3715072
TU8_PACKAGE_MD5 = "f041b5f6721d7ee578560bac21668826"
TU8_PACKAGE_SHA1 = "88d1c438814298b6da987b3ad5edc7e48a769ac9"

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


def check_rpf2(path: str, failures) -> None:
    """Sanity de la cabecera RPF2 sin clave (gta4_rpf_extractor.cpp:151-192)."""
    name = os.path.basename(path)
    try:
        size = os.path.getsize(path)
        with open(path, "rb") as f:
            header = f.read(20)
    except OSError as exc:
        print(f"{FAIL} {name} — no se puede leer: {exc}")
        failures.append(f"{name} ilegible")
        return
    if len(header) < 20 or struct.unpack_from("<I", header, 0)[0] != RPF2_MAGIC:
        print(f"{FAIL} {name} — cabecera no es RPF2 (magic incorrecto)")
        failures.append(f"{name} no es un RPF2 válido")
        return
    toc_size = struct.unpack_from("<I", header, 4)[0]
    entry_count = struct.unpack_from("<I", header, 8)[0]
    encrypted = struct.unpack_from("<I", header, 16)[0] != 0
    toc_end = RPF2_TOC_OFFSET + toc_size
    problems = []
    if entry_count == 0 or entry_count > RPF2_MAX_ENTRIES:
        problems.append(f"entry_count={entry_count} fuera de rango")
    if entry_count * RPF2_ENTRY_SIZE > toc_size:
        problems.append("la tabla de entradas excede el tamaño del TOC")
    if toc_end > size:
        problems.append(f"TOC declarado (0x{toc_end:X}) excede el archivo (0x{size:X}) — truncado")
    if problems:
        print(f"{FAIL} {name} — {fmt_size(size)}: {'; '.join(problems)}")
        failures.append(f"{name} RPF2 malformado/truncado")
        return
    print(f"{PASS} {name} — {fmt_size(size)}: RPF2 íntegro ({entry_count} entradas, "
          f"TOC {fmt_size(toc_size)}, {'cifrado' if encrypted else 'sin cifrar'})")


def find_stfs_tool(explicit: str) -> str:
    """Localiza extract_stfs.py (360tools). --stfs-tool, env GT4_360TOOLS o rutas típicas."""
    if explicit:
        return explicit
    env = os.environ.get("GT4_360TOOLS", "")
    if env:
        candidate = os.path.join(env, "tools", "extract_stfs.py")
        if os.path.isfile(candidate):
            return candidate
    here = os.path.dirname(os.path.abspath(__file__))
    for candidate in (
        os.path.join(here, "..", "..", "thirdparty", "360tools", "tools", "extract_stfs.py"),
        os.path.join(here, "..", "360tools", "tools", "extract_stfs.py"),
        "extract_stfs.py",
    ):
        if os.path.isfile(os.path.abspath(candidate)):
            return os.path.abspath(candidate)
    return ""


def extract_stfs(package_path: str, dest_dir: str, tool: str) -> str:
    """Extrae el paquete STFS con extract_stfs.py (360tools). Devuelve la ruta del
    default.xexp encontrado o '' si no apareció."""
    result = subprocess.run([sys.executable, tool, package_path, dest_dir],
                            capture_output=True, text=True, timeout=300)
    if result.returncode != 0:
        print(f"{FAIL} el paquete no se pudo montar como STFS (extract_stfs.py rc={result.returncode})")
        detail = (result.stderr or result.stdout or "").strip().splitlines()
        if detail:
            print(f"{INFO} detalle: {detail[-1][:160]}")
        return ""
    for root, _, files in os.walk(dest_dir):
        if "default.xexp" in files:
            return os.path.join(root, "default.xexp")
    print(f"{FAIL} el paquete STFS no contiene ningún default.xexp (el motor exige exactamente uno)")
    return ""


def validate_xexp_pair(xexp_path: str, base_bytes: bytes, label: str, failures) -> bool:
    """Réplica de ValidatePatch con los pines REALES del motor (gta4_installer.cpp:330-358)."""
    with open(xexp_path, "rb") as f:
        patch_bytes = f.read()
    patch_info = xi.parse_xex(patch_bytes)
    base_info = xi.parse_xex(base_bytes)
    if "error" in base_info or "error" in patch_info:
        reason = base_info.get("error") or patch_info.get("error")
        print(f"{FAIL} {label} — cabecera inválida: {reason}")
        failures.append(f"{label} inválido")
        return False
    rsa_off = base_info["security_offset"] + xi.RSA_OFFSET
    base_info["security"]["_rsa_bytes"] = base_bytes[rsa_off:rsa_off + xi.RSA_SIZE]
    pair = xi.validate_patch_pair(base_info, patch_info, patch_bytes)
    if pair["ok"]:
        print(f"{PASS} {label} — XEXP v8 válido para este XEX base (flags delta, target "
              f"{xi.fmt_version(xi.REQUIRED_TARGET_VERSION)}, digest de firma enlazado, "
              f"SHA-256 oficial {xi.REQUIRED_PATCH_SHA256[:12]}…)")
        return True
    print(f"{FAIL} {label} — {pair['reason']}")
    failures.append(f"{label} no es el TU v8 oficial para este XEX")
    return False


def check_tu_source(tu_path: str, base_bytes: bytes, failures, stfs_tool: str) -> None:
    """Valida la fuente del TU8: default.xexp crudo o paquete STFS oficial."""
    name = os.path.basename(tu_path)
    size = os.path.getsize(tu_path)
    if name.lower().endswith(".xexp"):
        print(f"{PASS} {name} — {fmt_size(size)} (XEXP crudo)")
        validate_xexp_pair(tu_path, base_bytes, name, failures)
        return
    # Paquete (STFS del TU oficial): referencia conocida-buena + extracción.
    print(f"{INFO} {name} — {fmt_size(size)} (paquete del TU8; el oficial USA es "
          f"{TU8_PACKAGE_NAME}, {fmt_size(TU8_PACKAGE_SIZE)})")
    if size == TU8_PACKAGE_SIZE:
        with open(tu_path, "rb") as f:
            data = f.read()
        md5 = hashlib.md5(data).hexdigest()
        sha1 = hashlib.sha1(data).hexdigest()
        if md5 == TU8_PACKAGE_MD5 and sha1 == TU8_PACKAGE_SHA1:
            print(f"{PASS} {name} — MD5/SHA-1 coinciden con el paquete TU8 USA oficial "
                  f"probado por el upstream")
        else:
            print(f"{WARN} {name} — tamaño coincide pero MD5/SHA-1 difieren del paquete "
                  f"oficial de referencia; se decide por el contenido del XEXP")
    if not stfs_tool:
        print(f"{FAIL} no se encontró extract_stfs.py (pasa --stfs-tool o define GT4_360TOOLS)")
        failures.append("herramienta STFS no disponible")
        return
    with tempfile.TemporaryDirectory(prefix="gta4_tu_") as tmp:
        extracted = extract_stfs(tu_path, tmp, stfs_tool)
        if extracted:
            validate_xexp_pair(extracted, base_bytes, f"{name} → default.xexp", failures)


def make_rpf2_fixture(toc_size: int = 0x20, entry_count: int = 2) -> bytes:
    """Fixture RPF2 sintético (cabecera de 20 bytes + padding hasta 0x800 + TOC)."""
    header = struct.pack("<IIIII", RPF2_MAGIC, toc_size, entry_count, 0, 1)
    return header + b"\x00" * (RPF2_TOC_OFFSET - len(header)) + b"\x00" * toc_size


def with_fixture_pins(fn):
    """Ejecuta fn() con el pin RSA del motor sustituido por el del fixture sintético
    (solo para autopruebas). OJO: el pin es parámetro por defecto de classify()
    (evaluado en la definición), así que se parchea __kwdefaults__, no el módulo."""
    fixture_pin = hashlib.sha1(b"\xA5" * xi.RSA_SIZE).digest()
    saved = xi.classify.__kwdefaults__["pinned_rsa_sha1"]
    saved_xxh3 = xi.xxh3_64
    xi.classify.__kwdefaults__["pinned_rsa_sha1"] = fixture_pin
    xi.xxh3_64 = lambda data: None  # fixture ≠ retail: digest pendiente (no se compara)
    try:
        return fn()
    finally:
        xi.classify.__kwdefaults__["pinned_rsa_sha1"] = saved
        xi.xxh3_64 = saved_xxh3


def selftest() -> int:
    failures = []
    tmp = tempfile.mkdtemp(prefix="gta4_verify_selftest_")
    try:
        xex = xi.make_fixture()
        rpf = make_rpf2_fixture()

        # 1) Carpeta completa sintética (XEX fixture + RPFs fixture) sin TU8 → exit 0 con [PEND]
        game_dir = os.path.join(tmp, "full")
        os.makedirs(os.path.join(game_dir, "common"))
        os.makedirs(os.path.join(game_dir, "xbox360"))
        for name, blob in (("default.xex", xex), ("common.rpf", rpf),
                           ("xbox360.rpf", rpf), ("audio.rpf", rpf)):
            with open(os.path.join(game_dir, name), "wb") as f:
                f.write(blob)
        rc = with_fixture_pins(lambda: main_with(["--game-dir", game_dir]))
        check(failures, "carpeta sintética completa sin TU8 → exit 0 con TU8 [PEND]", rc == 0)

        # 2) XEX corrupto → exit 2 (un XEX inválido NUNCA es éxito)
        bad_dir = os.path.join(tmp, "badxex")
        os.makedirs(bad_dir)
        for name in ("common.rpf", "xbox360.rpf", "audio.rpf"):
            with open(os.path.join(bad_dir, name), "wb") as f:
                f.write(rpf)
        os.makedirs(os.path.join(bad_dir, "common"))
        os.makedirs(os.path.join(bad_dir, "xbox360"))
        with open(os.path.join(bad_dir, "default.xex"), "wb") as f:
            f.write(b"NOPE" + xex[4:])
        rc = main_with(["--game-dir", bad_dir])
        check(failures, "XEX con magic corrupto → exit 2", rc == 2)

        # 3) RPF truncado → exit 2
        trunc_dir = os.path.join(tmp, "truncrpf")
        os.makedirs(os.path.join(trunc_dir, "common"))
        os.makedirs(os.path.join(trunc_dir, "xbox360"))
        with open(os.path.join(trunc_dir, "default.xex"), "wb") as f:
            f.write(xex)
        with open(os.path.join(trunc_dir, "common.rpf"), "wb") as f:
            f.write(rpf[:0x810])  # corta DENTRO del TOC declarado (0x800 + 0x20)
        for name in ("xbox360.rpf", "audio.rpf"):
            with open(os.path.join(trunc_dir, name), "wb") as f:
                f.write(rpf)
        rc = main_with(["--game-dir", trunc_dir])
        check(failures, "RPF2 truncado (TOC excede archivo) → exit 2", rc == 2)

        # 4) --tu con un archivo que no es STFS ni XEXP → exit 2 (carpeta completa:
        #    el fallo debe venir del TU, no de elementos faltantes)
        tu_dir = os.path.join(tmp, "tu")
        os.makedirs(os.path.join(tu_dir, "common"))
        os.makedirs(os.path.join(tu_dir, "xbox360"))
        with open(os.path.join(tu_dir, "default.xex"), "wb") as f:
            f.write(xex)
        for name in ("common.rpf", "xbox360.rpf", "audio.rpf"):
            with open(os.path.join(tu_dir, name), "wb") as f:
                f.write(rpf)
        with open(os.path.join(tu_dir, "garbage.bin"), "wb") as f:
            f.write(b"\x00" * 64)
        rc = with_fixture_pins(lambda: main_with(
            ["--game-dir", tu_dir, "--tu", os.path.join(tu_dir, "garbage.bin")]))
        check(failures, "--tu con archivo no-STFS → exit 2", rc == 2)

        # 5) default.xexp hermano inválido (pines reales) → exit 2
        xexp_dir = os.path.join(tmp, "xexp")
        os.makedirs(os.path.join(xexp_dir, "common"))
        os.makedirs(os.path.join(xexp_dir, "xbox360"))
        with open(os.path.join(xexp_dir, "default.xex"), "wb") as f:
            f.write(xex)
        with open(os.path.join(xexp_dir, "default.xexp"), "wb") as f:
            f.write(b"XEX2" + b"\x00" * 0x100)  # no es el TU v8 real
        for name in ("common.rpf", "xbox360.rpf", "audio.rpf"):
            with open(os.path.join(xexp_dir, name), "wb") as f:
                f.write(rpf)
        rc = with_fixture_pins(lambda: main_with(["--game-dir", xexp_dir]))
        check(failures, "default.xexp hermano que no es el TU v8 real → exit 2", rc == 2)
    finally:
        import shutil
        shutil.rmtree(tmp, ignore_errors=True)

    print()
    if failures:
        print(f"SELFTEST: {len(failures)} fallo(s): {', '.join(failures)}")
        return 1
    print("SELFTEST: verificador íntegro (fuente válida, XEX corrupto, RPF truncado, TU ausente/inválido).")
    return 0


def check(failures, name, ok):
    print(f"  [{'OK' if ok else 'FALLO'}] {name}")
    if not ok:
        failures.append(name)


def main_with(argv):
    saved = sys.argv
    sys.argv = ["verify_game_files.py"] + argv
    try:
        return main()
    finally:
        sys.argv = saved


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


def main() -> int:
    ap = argparse.ArgumentParser(
        description="Verificador local de la carpeta del juego GTA IV X360 (solo lectura, sin red)")
    ap.add_argument("--game-dir", help="carpeta extraída del disco (estructura GDFX)")
    ap.add_argument("--xex", help="ruta directa a un default.xex (opcional)")
    ap.add_argument("--tu", help="ruta al TU8: default.xexp crudo o paquete STFS oficial "
                                 "(TU_1A581VI_000000K000000.0000000000205)")
    ap.add_argument("--stfs-tool", help="ruta a extract_stfs.py de 360tools "
                                        "(por defecto: GT4_360TOOLS o rutas típicas)")
    ap.add_argument("--selftest", action="store_true", help="batería de autopruebas con fixtures")
    args = ap.parse_args()

    if args.selftest:
        return selftest()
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

    # --- Cabeceras RPF2 (sanity sin clave; gta4_rpf_extractor.cpp:151-192) ---
    print("\n--- Cabeceras RPF2 (integridad estructural sin clave) ---")
    for name in ("common.rpf", "xbox360.rpf", "audio.rpf"):
        p = os.path.join(game_dir, name)
        if os.path.isfile(p):
            check_rpf2(p, failures)

    # --- XEX: inspección estructural real (réplica del motor) ---
    print("\n--- default.xex (inspección estructural XEX2) ---")
    xex_path = os.path.join(game_dir, "default.xex")
    if not os.path.isfile(xex_path):
        print(f"{FAIL} default.xex no presente — nada que validar")
        return 2
    with open(xex_path, "rb") as f:
        base_bytes = f.read()
    rc = inspect_xex(xex_path, failures)
    if rc != 0:
        return 2  # un XEX inválido NUNCA es una inspección exitosa

    # --- TU v8: exigido por el instalador del motor para instalar (no viene del disco) ---
    print("\n--- Title update v8 (exigido por el instalador del motor: gta4_installer.cpp:958) ---")
    xexp_path = os.path.join(game_dir, INSTALL_EXTRA)
    tu_pending = True
    if os.path.isfile(xexp_path):
        validate_xexp_pair(xexp_path, base_bytes, "default.xexp", failures)
        tu_pending = False
    elif args.tu:
        check_tu_source(os.path.abspath(args.tu), base_bytes, failures,
                        find_stfs_tool(args.stfs_tool))
        tu_pending = False
    else:
        print(f"{WARN} TU8 NO presente — el instalador del motor lo EXIGE para el staging "
              f"(default.xexp hermano o paquete STFS). Fuente oficial USA conocida-buena: "
              f"{TU8_PACKAGE_NAME} ({fmt_size(TU8_PACKAGE_SIZE)}; MD5 {TU8_PACKAGE_MD5}). "
              f"No se marca como instalado.")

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
    if tu_pending:
        print("Siguiente requisito (fuera de la carpeta): el TU8 (default.xexp o paquete STFS "
              "oficial) para que el instalador del motor complete el staging en el dispositivo.")
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        sys.exit(130)
