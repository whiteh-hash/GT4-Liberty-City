#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
xex_inspect.py — inspector XEX2/XEXP estructural, réplica 1:1 de la validación que
el motor LibertyDroid (c069598, GPL-3.0) aplica a su material:

- ParseGameXex            (rexglue_glue/eflc/install/gta4_source_inspector.cpp:263-359)
- ClassifyGameSourceMetadata (ídem :443-490)
- ParseXex / ValidatePatch   (rexglue_glue/eflc/install/gta4_installer.cpp:252-358)

Estructuras según third_party/rexglue/include/rex/system/util/xex2_info.h
(xex2_header:542, xex2_opt_header:533, xex2_opt_execution_info:477,
 xex2_opt_delta_patch_descriptor:453, xex2_security_info:564, xex2_version:380).

- Parseo REAL de la cabecera (tabla de headers opcionales de 8 bytes clave+offset,
  no búsqueda de bytes). Sin red, solo lectura.
- Estado «supported» solo con todos los campos del retail 1.00 USA correctos.
  El digest XXH3-64 del archivo completo (kRequiredBaseXexXxh3) exige el módulo
  `xxhash`; sin él el estado es «supported-pending-digest» y el motor decidirá
  igualmente con su propio digest.

Uso:
    python3 xex_inspect.py <default.xex>              [--json]
    python3 xex_inspect.py <default.xexp> --base <default.xex> [--json]
    python3 xex_inspect.py --selftest

Códigos de salida: 0 = aceptado (o selftest OK) · 2 = rechazado/inválido · 3 = uso incorrecto.
"""

import argparse
import hashlib
import json
import struct
import sys

# ---- Constantes del motor (xex2_info.h y gta4_source_inspector.cpp / gta4_installer.cpp) ----
XEX_MAGIC = b"XEX2"

XEX_HEADER_FILE_FORMAT_INFO = 0x000003FF      # xex2_info.h:285
XEX_HEADER_DELTA_PATCH_DESCRIPTOR = 0x000005FF  # xex2_info.h:286
XEX_HEADER_EXECUTION_INFO = 0x00040006        # xex2_info.h:305

XEX_MODULE_TITLE = 0x00000001                 # xex2_info.h:119
XEX_MODULE_MODULE_PATCH = 0x00000010          # xex2_info.h:123
XEX_MODULE_PATCH_DELTA = 0x00000040           # xex2_info.h:125

XEX_REGION_NTSCU = 0x000000FF                 # xex2_info.h:108 (región USA EXACTA)
XEX_REGION_ALL = 0xFFFFFFFF                   # xex2_info.h:115
XEX_REGION_NTSCJ = 0x0000FF00                 # máscara informativa (Nomenclatura del motor)
XEX_REGION_PAL = 0x00FF0000                   # máscara informativa

XEX_ENCRYPTION_NONE = 0                       # xex2_info.h:317
XEX_ENCRYPTION_NORMAL = 1                     # xex2_info.h:318
XEX_COMPRESSION_NONE = 0
XEX_COMPRESSION_BASIC = 1
XEX_COMPRESSION_NORMAL = 2                    # xex2_info.h:324

XEX_SECTION_CODE = 1                          # xex2_info.h:61
XEX_SECTION_DATA = 2                          # xex2_info.h:62
XEX_SECTION_READONLY_DATA = 3                 # xex2_info.h:63

# ---- Pines del motor para GTA IV USA (gta4_source_inspector.cpp:38-52, gta4_installer.cpp:46-52) ----
GTA4_TITLE_ID = 0x545407F2
GTA4_USA_MEDIA_ID = 0x6AC07221
REQUIRED_BASE_VERSION = 0x00000005            # "0.0.0.5" — retail 1.00
REQUIRED_TARGET_VERSION = 0x00000805          # "0.0.8.5" — TU v8
REQUIRED_RSA_SIGNATURE_SHA1 = bytes.fromhex("192b3f567c59360c6ce211820d776f6b25251a89")
REQUIRED_BASE_XEX_XXH3 = 2823947441600373906  # XXH3-64 del archivo COMPLETO
REQUIRED_PATCH_SHA256 = "480aee5e2b42707791e7571bb8407c5bb3f6c7534f07f9beb426db4cfc648fd3"
EMBEDDED_TARGET_XEX_SHA256 = "8268fdc91f83c4288e1db8319a109e622865497d1405d9f4ca98f46830d1ff21"

MAX_METADATA_SIZE = 64 * 1024 * 1024          # kMaximumMetadataFileSize
MAX_OPTIONAL_HEADERS = 4096                   # kMaximumOptionalHeaders

HEADER_PREFIX = 0x18                          # sizeof(xex2_header) hasta headers[]
OPT_HEADER_SIZE = 8                           # sizeof(xex2_opt_header)
EXEC_INFO_SIZE = 0x18                         # sizeof(xex2_opt_execution_info)
DELTA_DESC_PREFIX = 0x4C                      # offsetof(xex2_opt_delta_patch_descriptor, info)
SECURITY_PREFIX = 0x184                       # offsetof(xex2_security_info, page_descriptors)
RSA_OFFSET = 0x08
RSA_SIZE = 0x100

try:
    import xxhash as _xxhash
except ImportError:  # pragma: no cover
    _xxhash = None


def fmt_version(value: int) -> str:
    """Formato del motor: major.minor.build.qfe (xex2_version, xex2_info.h:380-388)."""
    major = (value >> 28) & 0xF
    minor = (value >> 24) & 0xF
    build = (value >> 8) & 0xFFFF
    qfe = value & 0xFF
    return f"{major}.{minor}.{build}.{qfe}"


def fmt_region(region: int) -> str:
    if region == XEX_REGION_ALL:
        return "Region Free"
    names = []
    if region & XEX_REGION_NTSCU:
        names.append("USA")
    if region & XEX_REGION_NTSCJ:
        names.append("Japan/Asia")
    if region & XEX_REGION_PAL:
        names.append("PAL")
    if not names:
        return f"Unknown ({region:08X})"
    return " + ".join(names)


def be32(data: bytes, offset: int) -> int:
    return struct.unpack_from(">I", data, offset)[0]


def parse_xex(data: bytes) -> dict:
    """
    Réplica de ParseGameXex + ParseXex. Devuelve dict con 'error' o campos
    estructurales completos. Lanza nada; todos los fallos son errores con texto.
    """
    out = {"file_size": len(data)}
    if len(data) < HEADER_PREFIX or data[:4] != XEX_MAGIC:
        out["error"] = "default.xex does not have a valid XEX2 magic/header prefix."
        return out
    if len(data) > MAX_METADATA_SIZE:
        out["error"] = "default.xex exceeds the bounded metadata inspection size."
        return out

    module_flags = be32(data, 0x04)
    header_size = be32(data, 0x08)
    security_offset = be32(data, 0x10)
    header_count = be32(data, 0x14)
    out.update(module_flags=module_flags, header_size=header_size,
               security_offset=security_offset, header_count=header_count)

    if header_size < HEADER_PREFIX or header_size > len(data):
        out["error"] = "The XEX2 header size is outside the file bounds."
        return out
    if header_count > MAX_OPTIONAL_HEADERS or \
            header_count > (header_size - HEADER_PREFIX) // OPT_HEADER_SIZE:
        out["error"] = "The XEX2 optional-header count exceeds the bounded header table."
        return out
    table_end = HEADER_PREFIX + header_count * OPT_HEADER_SIZE

    # Security info (xex2_security_info)
    sec = None
    if security_offset > header_size or SECURITY_PREFIX + 0x18 > header_size - security_offset:
        out["error"] = "The XEX2 security information is missing, truncated, or overlaps the header table."
        return out
    sec_base = security_offset
    sec_header_size = be32(data, sec_base + 0x00)
    page_desc_count = be32(data, sec_base + 0x180)
    if sec_header_size < SECURITY_PREFIX or sec_header_size > header_size - security_offset or \
            page_desc_count > (sec_header_size - SECURITY_PREFIX) // 0x18:
        out["error"] = "The XEX2 security information has invalid bounded descriptor data."
        return out
    if security_offset + RSA_OFFSET + RSA_SIZE > len(data):
        out["error"] = "The XEX2 RSA signature is truncated."
        return out
    rsa = data[sec_base + RSA_OFFSET:sec_base + RSA_OFFSET + RSA_SIZE]
    sec = {
        "image_size": be32(data, sec_base + 0x04),
        "rsa_signature_sha1": hashlib.sha1(rsa).hexdigest(),
        "rsa_signature_sha256": hashlib.sha256(rsa).hexdigest(),
        "load_address": be32(data, sec_base + 0x110),
        "region": be32(data, sec_base + 0x178),
        "allowed_media_types": be32(data, sec_base + 0x17C),
        "page_descriptor_count": page_desc_count,
    }
    pages = {XEX_SECTION_CODE: 0, XEX_SECTION_DATA: 0, XEX_SECTION_READONLY_DATA: 0, "other": 0}
    for i in range(page_desc_count):
        off = sec_base + SECURITY_PREFIX + i * 0x18
        if off + 4 > len(data):
            break
        value = be32(data, off)
        info_type = value & 0xF
        page_count = (value >> 4) & 0x0FFFFFFF
        if info_type in pages:
            pages[info_type] += page_count
        else:
            pages["other"] += page_count
    sec["pages"] = pages
    out["security"] = sec

    # Tabla de headers opcionales (8 bytes: clave + valor/offset)
    exec_info = None
    delta = None
    fmt_info = None
    seen_exec = False
    for index in range(header_count):
        base = HEADER_PREFIX + index * OPT_HEADER_SIZE
        key = be32(data, base)
        value = be32(data, base + 4)
        if key == XEX_HEADER_EXECUTION_INFO:
            if seen_exec:
                out["error"] = "The XEX2 image contains duplicate execution-information headers."
                return out
            if value < table_end or value > header_size or EXEC_INFO_SIZE > header_size - value:
                out["error"] = "The XEX2 execution-information header is outside the bounded header data."
                return out
            exec_info = {
                "media_id": be32(data, value + 0x00),
                "version_value": be32(data, value + 0x04),
                "base_version_value": be32(data, value + 0x08),
                "title_id": be32(data, value + 0x0C),
                "platform": data[value + 0x10],
                "executable_table": data[value + 0x11],
                "disc_number": data[value + 0x12],
                "disc_count": data[value + 0x13],
                "savegame_id": be32(data, value + 0x14),
            }
            seen_exec = True
        elif key == XEX_HEADER_DELTA_PATCH_DESCRIPTOR:
            if value < table_end or value > header_size or DELTA_DESC_PREFIX > header_size - value:
                out["error"] = "The XEXP delta descriptor is out of bounds."
                return out
            delta = {
                "target_version_value": be32(data, value + 0x04),
                "source_version_value": be32(data, value + 0x08),
                "digest_source": data[value + 0x0C:value + 0x0C + 0x14].hex(),
                "size_of_target_headers": be32(data, value + 0x30),
                "delta_image_source_offset": be32(data, value + 0x40),
                "delta_image_source_size": be32(data, value + 0x44),
                "delta_image_target_offset": be32(data, value + 0x48),
            }
        elif key == XEX_HEADER_FILE_FORMAT_INFO:
            # xex2_opt_file_format_info (xex2_info.h:369-377): {be<u32> info_size,
            # be<u16> encryption_type, be<u16> compression_type, union compression_info}
            if value < table_end or value > header_size or 0x08 > header_size - value:
                out["error"] = "The XEX2 file-format header is outside the bounded header data."
                return out
            fmt_info = {
                "info_size": be32(data, value + 0x00),
                "encryption_type": struct.unpack_from(">H", data, value + 0x04)[0],
                "compression_type": struct.unpack_from(">H", data, value + 0x06)[0],
            }
    if exec_info is None:
        # Una imagen PATCH legítima (XEXP: MODULE_PATCH|PATCH_DELTA + descriptor delta)
        # no lleva execution-information: eso lo exige el propio motor, que la parsea
        # por la vía del delta descriptor (ValidatePatch usa delta_target_version etc.).
        patch_bits = XEX_MODULE_MODULE_PATCH | XEX_MODULE_PATCH_DELTA
        if delta is not None and (module_flags & patch_bits) == patch_bits:
            out["is_patch"] = True
        else:
            out["error"] = "The XEX2 image is missing its execution-information header."
            return out
    out["execution_info"] = exec_info
    out["delta_patch"] = delta
    out["file_format"] = fmt_info
    return out


def classify(info: dict, *, xxh3_digest=None,
             pinned_rsa_sha1=REQUIRED_RSA_SIGNATURE_SHA1,
             pinned_xxh3=REQUIRED_BASE_XEX_XXH3) -> dict:
    """Réplica de ClassifyGameSourceMetadata + gate XXH3 de InspectGameXex."""
    if "error" in info:
        return {"status": "corrupt-image", "reason": info["error"]}
    exec_info = info["execution_info"]
    sec = info["security"]
    result = {
        "title_id": exec_info["title_id"],
        "media_id": exec_info["media_id"],
        "xex_version": exec_info["version_value"],
        "base_version": exec_info["base_version_value"],
        "region": sec["region"],
        "rsa_signature_sha1": sec["rsa_signature_sha1"],
        "disc_number": exec_info["disc_number"],
        "disc_count": exec_info["disc_count"],
    }
    if info["module_flags"] != XEX_MODULE_TITLE:
        result["status"], result["reason"] = "corrupt-image", \
            "default.xex does not have the required retail title-module flags."
    elif exec_info["title_id"] != GTA4_TITLE_ID:
        result["status"], result["reason"] = "wrong-game", \
            f"Title ID {exec_info['title_id']:08X} is not Grand Theft Auto IV ({GTA4_TITLE_ID:08X})."
    elif exec_info["media_id"] != GTA4_USA_MEDIA_ID:
        result["status"], result["reason"] = "wrong-media-id", \
            f"Media ID {exec_info['media_id']:08X} is not the supported USA retail media ({GTA4_USA_MEDIA_ID:08X})."
    elif sec["region"] != XEX_REGION_NTSCU:
        result["status"], result["reason"] = "wrong-region", \
            (f"The source is {fmt_region(sec['region'])}; exact USA region flags "
             f"({XEX_REGION_NTSCU:08X}) are required. Region-free and multi-region images are unsupported.")
    elif exec_info["version_value"] != REQUIRED_BASE_VERSION or \
            exec_info["base_version_value"] != REQUIRED_BASE_VERSION:
        result["status"], result["reason"] = "wrong-revision", \
            (f"XEX/base versions {fmt_version(exec_info['version_value'])}/"
             f"{fmt_version(exec_info['base_version_value'])} do not match retail 1.00 "
             f"({fmt_version(REQUIRED_BASE_VERSION)}/{fmt_version(REQUIRED_BASE_VERSION)}).")
    elif sec["rsa_signature_sha1"] != pinned_rsa_sha1.hex():
        result["status"], result["reason"] = "wrong-signature", \
            "The XEX RSA signature does not match the retail 1.00 source required by the v8 patch."
    elif xxh3_digest is not None and xxh3_digest != pinned_xxh3:
        result["status"], result["reason"] = "wrong-executable", \
            "The complete default.xex does not match GTA IV USA retail 1.00."
    elif xxh3_digest is None:
        result["status"] = "supported-pending-digest"
        result["reason"] = ("Metadatos correctos; digest XXH3-64 del archivo completo SIN verificar "
                            "(instala el módulo 'xxhash' o deja que el motor lo valide).")
    else:
        result["status"] = "supported"
        result["reason"] = "GTA IV USA retail 1.00 — todos los campos y el digest completo coinciden."
    return result


def xxh3_64(data: bytes):
    """XXH3-64 con seed 0 (mismo cálculo que XXH3_64bits del motor). None si no hay módulo."""
    if _xxhash is None:
        return None
    return _xxhash.xxh3_64_intdigest(data)


def validate_patch_pair(base_info: dict, patch_info: dict, patch_bytes: bytes, *,
                        pinned_patch_sha256=REQUIRED_PATCH_SHA256,
                        pinned_target_version=REQUIRED_TARGET_VERSION) -> dict:
    """Réplica de ValidatePatch (gta4_installer.cpp:330-358), en el mismo orden."""
    patch_flags = XEX_MODULE_MODULE_PATCH | XEX_MODULE_PATCH_DELTA
    if (patch_info.get("module_flags", 0) & patch_flags) != patch_flags or \
            patch_info.get("delta_patch") is None:
        return {"ok": False, "reason": "The selected update does not contain a delta XEXP patch."}
    delta = patch_info["delta_patch"]
    if delta["target_version_value"] != pinned_target_version:
        return {"ok": False, "reason": "This build requires the GTA IV v8 (0.0.8.5) title update."}
    if base_info.get("execution_info") is None:
        return {"ok": False, "reason": "El XEX base no tiene execution info (no se puede emparejar)."}
    if delta["source_version_value"] != base_info["execution_info"]["version_value"]:
        return {"ok": False, "reason": "The selected title update does not target this base-game revision."}
    if hashlib.sha256(patch_bytes).hexdigest() != pinned_patch_sha256:
        return {"ok": False, "reason": "The selected XEXP is not the supported GTA IV v8 patch."}
    digest = hashlib.sha1(base_info["security"]["_rsa_bytes"]).digest()
    if digest != bytes.fromhex(delta["digest_source"]):
        return {"ok": False, "reason": "The title update signature does not match the selected base XEX."}
    return {"ok": True, "reason": "XEXP v8 válido para este XEX base."}


def print_report(info: dict, verdict: dict, path: str) -> None:
    print(f"== Inspección XEX2 (estructural) — {path} ==")
    if "error" in info:
        print(f"  ERROR DE PARSEO: {info['error']}")
        print(f"  Estado: {verdict['status']}")
        return
    exec_info = info["execution_info"]
    sec = info["security"]
    print(f"  Tamaño archivo:        {info['file_size']:,} bytes")
    print(f"  Module flags:          0x{info['module_flags']:08X} (TITLE={bool(info['module_flags'] & XEX_MODULE_TITLE)})")
    print(f"  Header size/count:     0x{info['header_size']:X} / {info['header_count']} entradas")
    print(f"  Media ID:              {exec_info['media_id']:08X}  (esperado {GTA4_USA_MEDIA_ID:08X})")
    print(f"  Title ID:              {exec_info['title_id']:08X}  (esperado {GTA4_TITLE_ID:08X})")
    print(f"  Versión XEX:           {fmt_version(exec_info['version_value'])}  (0x{exec_info['version_value']:08X})")
    print(f"  Versión base:          {fmt_version(exec_info['base_version_value'])}  (0x{exec_info['base_version_value']:08X})")
    print(f"  Disco:                 {exec_info['disc_number']}/{exec_info['disc_count']}")
    print(f"  Región:                {fmt_region(sec['region'])} (0x{sec['region']:08X}) — motor exige 0x{XEX_REGION_NTSCU:08X} exacta")
    print(f"  Imagen (security):     0x{sec['image_size']:X} bytes · load 0x{sec['load_address']:08X}")
    print(f"  SHA-1 firma RSA:       {sec['rsa_signature_sha1']}")
    if sec["pages"].get(XEX_SECTION_CODE) or sec["pages"].get(XEX_SECTION_DATA) or sec["pages"].get(XEX_SECTION_READONLY_DATA):
        print(f"  Secciones (páginas):   code={sec['pages'][XEX_SECTION_CODE]} data={sec['pages'][XEX_SECTION_DATA]} "
              f"ro={sec['pages'][XEX_SECTION_READONLY_DATA]} otras={sec['pages']['other']}")
    ff = info.get("file_format")
    if ff:
        enc = {0: "none", 1: "normal"}.get(ff["encryption_type"], str(ff["encryption_type"]))
        comp = {0: "none", 1: "basic", 2: "normal", 3: "delta"}.get(
            ff["compression_type"], str(ff["compression_type"]))
        print(f"  Formato:               cifrado={enc} ({ff['encryption_type']}) "
              f"compresión={comp} ({ff['compression_type']}) · info_size=0x{ff['info_size']:X}")
    print(f"  Estado:                {verdict['status']}")
    print(f"  Detalle:               {verdict['reason']}")


def make_fixture(*, title=GTA4_TITLE_ID, media=GTA4_USA_MEDIA_ID, version=REQUIRED_BASE_VERSION,
                 base_version=REQUIRED_BASE_VERSION, region=XEX_REGION_NTSCU,
                 module_flags=XEX_MODULE_TITLE, rsa=b"\xA5" * RSA_SIZE) -> bytes:
    """Fixture XEX2 estructuralmente válido (para --selftest; NO es el retail real)."""
    blocks = []
    exec_info = struct.pack(">IIII4BI", media, version, base_version, title, 3, 1, 1, 1, 0)
    fmt = struct.pack(">IHH", 0x14, XEX_ENCRYPTION_NORMAL, XEX_COMPRESSION_NORMAL)
    sec = bytearray(SECURITY_PREFIX + 0x18)
    struct.pack_into(">I", sec, 0x00, SECURITY_PREFIX + 0x18)
    struct.pack_into(">I", sec, 0x04, 0x400000)
    sec[RSA_OFFSET:RSA_OFFSET + RSA_SIZE] = rsa
    struct.pack_into(">I", sec, 0x110, 0x82000000)
    struct.pack_into(">I", sec, 0x178, region)
    struct.pack_into(">I", sec, 0x180, 1)
    struct.pack_into(">I", sec, SECURITY_PREFIX, (XEX_SECTION_CODE | (8 << 4)))
    offset = HEADER_PREFIX + 2 * OPT_HEADER_SIZE
    exec_off, fmt_off, sec_off = offset, offset + len(exec_info), offset + len(exec_info) + len(fmt)
    header = bytearray(b"XEX2" + struct.pack(">IIIII", module_flags, 0, 0, sec_off, 2))
    header += struct.pack(">II", XEX_HEADER_EXECUTION_INFO, exec_off)
    header += struct.pack(">II", XEX_HEADER_FILE_FORMAT_INFO, fmt_off)
    header += exec_info + fmt + sec
    struct.pack_into(">I", header, 0x08, len(header))
    return bytes(header) + b"\x00" * 0x1000


def selftest() -> int:
    failures = []
    rsa = b"\xA5" * RSA_SIZE
    fixture = make_fixture(rsa=rsa)

    def check(name, ok, detail=""):
        print(f"  [{'OK' if ok else 'FALLO'}] {name}" + (f" — {detail}" if detail and not ok else ""))
        if not ok:
            failures.append(name)

    # 1) Fixture metadatos correctos → pasa TODOS los campos (firma/pin anulados para probar la cadena)
    info = parse_xex(fixture)
    fixture_rsa_sha1 = hashlib.sha1(rsa).hexdigest()
    verdict = classify(info, pinned_rsa_sha1=bytes.fromhex(fixture_rsa_sha1), pinned_xxh3=None)
    check("fixture válido → campos OK y estado supported-pending-digest",
          "error" not in info and verdict["status"] == "supported-pending-digest",
          f"status={verdict.get('status')} reason={verdict.get('reason')}")
    check("fixture → title/media/versión/región correctos",
          info["execution_info"]["title_id"] == GTA4_TITLE_ID and
          info["execution_info"]["media_id"] == GTA4_USA_MEDIA_ID and
          info["execution_info"]["version_value"] == REQUIRED_BASE_VERSION and
          info["security"]["region"] == XEX_REGION_NTSCU)

    # 2-6) Manipulaciones → cada puerta del motor dispara su estado, en el orden del motor
    cases = [
        ("title alterado → wrong-game", dict(title=0x5454085B), "wrong-game"),
        ("media alterado → wrong-media-id", dict(media=0x06759F9C), "wrong-media-id"),
        ("región Region Free → wrong-region", dict(region=XEX_REGION_ALL), "wrong-region"),
        ("versión 8 → wrong-revision", dict(version=0x00000805), "wrong-revision"),
        ("firma real (pines reales) → wrong-signature", dict(), "wrong-signature"),
    ]
    for name, kwargs, expected in cases:
        tampered = make_fixture(**kwargs)
        v = classify(parse_xex(tampered))
        check(name, v["status"] == expected, f"status={v['status']} reason={v.get('reason')}")

    # 7) Magic inválido / truncado
    v = classify(parse_xex(b"NOPE" + fixture[4:]))
    check("magic inválido → corrupt-image", v["status"] == "corrupt-image", v.get("reason", ""))
    v = classify(parse_xex(fixture[:0x20]))
    check("archivo truncado → corrupt-image", v["status"] == "corrupt-image", v.get("reason", ""))

    # 8) Digest completo: xxhash presente → el fixture NO es el retail → wrong-executable
    digest = xxh3_64(fixture)
    if digest is not None:
        v = classify(parse_xex(fixture), xxh3_digest=digest,
                     pinned_rsa_sha1=bytes.fromhex(fixture_rsa_sha1))
        check("digest XXH3 activo → fixture no-retail = wrong-executable",
              v["status"] == "wrong-executable", v.get("reason", ""))
    else:
        print("  [INFO] módulo xxhash ausente: la puerta de digest completo queda pendiente (el motor la aplica igual)")

    # 9) Emparejamiento XEXP (ValidatePatch) con pin de SHA-256 anulado para probar la cadena lógica
    import tempfile, os
    with tempfile.TemporaryDirectory() as tmp:
        base_path = os.path.join(tmp, "default.xex")
        patch_path = os.path.join(tmp, "default.xexp")
        with open(base_path, "wb") as f:
            f.write(fixture)
        patch_rsa = b"\x5A" * RSA_SIZE
        exec_info = struct.pack(">IIII4BI", GTA4_USA_MEDIA_ID, 0x00000805, REQUIRED_BASE_VERSION,
                                GTA4_TITLE_ID, 3, 1, 1, 1, 0)
        fmt = struct.pack(">IHH", 0x14, XEX_ENCRYPTION_NORMAL, XEX_COMPRESSION_NORMAL)
        delta = bytearray(DELTA_DESC_PREFIX + 0x10)
        struct.pack_into(">I", delta, 0x00, DELTA_DESC_PREFIX + 0x10)
        struct.pack_into(">I", delta, 0x04, REQUIRED_TARGET_VERSION)
        struct.pack_into(">I", delta, 0x08, REQUIRED_BASE_VERSION)
        delta[0x0C:0x20] = hashlib.sha1(rsa).digest()  # digest_source = SHA1(firma del XEX base)
        sec = bytearray(SECURITY_PREFIX + 0x18)
        struct.pack_into(">I", sec, 0x00, SECURITY_PREFIX + 0x18)
        struct.pack_into(">I", sec, 0x04, 0x400000)
        sec[RSA_OFFSET:RSA_OFFSET + RSA_SIZE] = patch_rsa
        struct.pack_into(">I", sec, 0x178, XEX_REGION_NTSCU)
        struct.pack_into(">I", sec, 0x180, 1)
        offset = HEADER_PREFIX + 3 * OPT_HEADER_SIZE
        exec_off = offset
        fmt_off = exec_off + len(exec_info)
        delta_off = fmt_off + len(fmt)
        sec_off = delta_off + len(delta)
        header = bytearray(b"XEX2" + struct.pack(">IIIII",
                                                 XEX_MODULE_MODULE_PATCH | XEX_MODULE_PATCH_DELTA,
                                                 0, 0, sec_off, 3))
        header += struct.pack(">II", XEX_HEADER_EXECUTION_INFO, exec_off)
        header += struct.pack(">II", XEX_HEADER_FILE_FORMAT_INFO, fmt_off)
        header += struct.pack(">II", XEX_HEADER_DELTA_PATCH_DESCRIPTOR, delta_off)
        header += exec_info + fmt + bytes(delta) + sec
        struct.pack_into(">I", header, 0x08, len(header))
        patch = bytes(header) + b"\x00" * 0x400
        with open(patch_path, "wb") as f:
            f.write(patch)

        base_info = parse_xex(fixture)
        base_info["security"]["_rsa_bytes"] = rsa
        # Cadena lógica completa con pin de SHA-256 anulado (el SHA-256 real lo fija el motor)
        with open(patch_path, "rb") as f:
            patch_bytes = f.read()
        real_pin = REQUIRED_PATCH_SHA256
        ok = validate_patch_pair(base_info, parse_xex(patch), patch_bytes,
                                 pinned_patch_sha256=hashlib.sha256(patch_bytes).hexdigest())
        check("XEXP fixture → flags/delta/versions/digest OK (pin sha256 anulado)", ok["ok"], ok["reason"])
        ok = validate_patch_pair(base_info, parse_xex(patch), patch_bytes)  # pin REAL
        check("XEXP fixture con pin REAL → rechazado (no es el v8 oficial)",
              not ok["ok"] and "not the supported GTA IV v8 patch" in ok["reason"], ok["reason"])

        # target version errónea
        bad_delta = bytearray(patch)
        struct.pack_into(">I", bad_delta, be32(patch, 0x18 + 2 * OPT_HEADER_SIZE + 4) + 0x04, 0x00000705)
        ok = validate_patch_pair(base_info, parse_xex(bytes(bad_delta)), patch_bytes,
                                 pinned_patch_sha256=hashlib.sha256(patch_bytes).hexdigest())
        check("XEXP target 7 → requiere v8", not ok["ok"] and "v8" in ok["reason"], ok["reason"])

    print()
    if failures:
        print(f"SELFTEST: {len(failures)} fallo(s): {', '.join(failures)}")
        return 1
    print("SELFTEST: todos los casos en orden (cadena de validación del motor replicada).")
    return 0


def main() -> int:
    ap = argparse.ArgumentParser(description="Inspector XEX2/XEXP estructural (réplica de la validación del motor LibertyDroid)")
    ap.add_argument("xex", nargs="?", help="ruta al default.xex (o .xexp)")
    ap.add_argument("--base", help="XEX base para emparejar un XEXP (ValidatePatch)")
    ap.add_argument("--json", action="store_true", help="salida JSON")
    ap.add_argument("--selftest", action="store_true", help="ejecuta la batería de autopruebas")
    args = ap.parse_args()

    if args.selftest:
        return selftest()
    if not args.xex:
        ap.print_help()
        return 3

    with open(args.xex, "rb") as f:
        data = f.read()
    info = parse_xex(data)

    base_info = None
    if args.base:
        with open(args.base, "rb") as f:
            base_data = f.read()
        base_info = parse_xex(base_data)
        if "error" not in base_info:
            rsa_off = base_info["security_offset"] + RSA_OFFSET
            base_info["security"]["_rsa_bytes"] = base_data[rsa_off:rsa_off + RSA_SIZE]
        if args.xex.lower().endswith(".xexp") or "delta_patch" in info and info.get("delta_patch"):
            if "error" in base_info:
                print(json.dumps({"status": "corrupt-image", "reason": base_info["error"]}, ensure_ascii=False))
                return 2
            verdict = validate_patch_pair(base_info, info, data)
            if args.json:
                print(json.dumps({"patch_pair": verdict}, ensure_ascii=False, indent=2))
            else:
                print(f"== Emparejamiento XEXP — {args.xex} contra {args.base} ==")
                print(f"  Resultado: {'OK' if verdict['ok'] else 'RECHAZADO'} — {verdict['reason']}")
            return 0 if verdict["ok"] else 2

    if args.json:
        verdict = classify(info, xxh3_digest=xxh3_64(data))
        print(json.dumps({"info": {k: v for k, v in info.items() if k != "error"},
                          "verdict": verdict}, ensure_ascii=False, indent=2, default=str))
        return 0 if verdict["status"] in ("supported", "supported-pending-digest") else 2

    verdict = classify(info, xxh3_digest=xxh3_64(data))
    print_report(info, verdict, args.xex)
    return 0 if verdict["status"] in ("supported", "supported-pending-digest") else 2


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        sys.exit(130)
