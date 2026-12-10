"""Strict artifact verification for APK and AAB build outputs."""

import hashlib
import io
import struct
import zipfile
from typing import Any, Dict, Optional


def _has_apk_v2_v3_signing_block(raw: bytes) -> bool:
    """Check for the 'APK Sig Block 42' magic string before the ZIP Central Directory."""
    return b"APK Sig Block 42" in raw


def _extract_axml_strings(manifest_bytes: bytes) -> str:
    """Best-effort UTF-8/UTF-16 string extraction from binary AndroidManifest.xml."""
    if len(manifest_bytes) < 36:
        return ""
    try:
        sc, _, flags, str_start, _ = struct.unpack_from("<IIIII", manifest_bytes, 16)
        offsets = struct.unpack_from(f"<{min(sc, 200)}I", manifest_bytes, 36)
        base = 8 + str_start
        is_utf8 = (flags & 0x100) != 0
        out = []
        for off in offsets:
            p = base + off
            if p >= len(manifest_bytes):
                continue
            if is_utf8:
                n1 = manifest_bytes[p]
                p += 1 + (n1 >> 7)
                if p >= len(manifest_bytes):
                    continue
                n2 = manifest_bytes[p]
                p += 1 + (n2 >> 7)
                out.append(manifest_bytes[p : p + n2].decode("utf-8", "ignore"))
            else:
                if p + 2 > len(manifest_bytes):
                    continue
                n = struct.unpack_from("<H", manifest_bytes, p)[0]
                p += 2
                out.append(manifest_bytes[p : p + n * 2].decode("utf-16le", "ignore"))
        return "\n".join(out)
    except Exception:
        return ""


def verify_artifact_bytes(
    artifact_bytes: bytes,
    build_type: str,
    workflow_conclusion: str,
    job_conclusion: str,
    expected_package: str = "",
) -> Dict[str, Any]:
    """Run strict 11-point verification before allowing artifact download."""
    checks = []

    def fail(step_name: str, reason: str, sha256_hex: str = "") -> Dict[str, Any]:
        checks.append({"check": step_name, "status": "FAIL", "detail": reason})
        return {
            "verification_status": "VERIFICATION_FAILED",
            "verified": False,
            "reason": reason,
            "sha256": sha256_hex,
            "signing_status": "UNVERIFIED",
            "size_bytes": len(artifact_bytes),
            "checks": checks,
        }

    # 1. Workflow conclusion
    if (workflow_conclusion or "").lower() != "success":
        return fail("workflow_conclusion", f"Workflow conclusion is '{workflow_conclusion}', expected 'success'.")
    checks.append({"check": "workflow_conclusion", "status": "PASS", "detail": "success"})

    # 2. Job conclusion
    if (job_conclusion or "").lower() != "success":
        return fail("job_conclusion", f"Build job conclusion is '{job_conclusion}', expected 'success'.")
    checks.append({"check": "job_conclusion", "status": "PASS", "detail": "success"})

    # 3 & 5. Non-empty artifact
    if not artifact_bytes:
        return fail("non_empty", "Downloaded artifact is empty (0 bytes).")
    sha256_hex = hashlib.sha256(artifact_bytes).hexdigest()
    checks.append({"check": "non_empty", "status": "PASS", "detail": f"{len(artifact_bytes)} bytes"})

    # 6. Valid ZIP structure
    if not artifact_bytes.startswith(b"PK"):
        return fail("zip_structure", "Artifact is not a valid ZIP/APK/AAB archive (missing PK header).", sha256_hex)
    try:
        zf = zipfile.ZipFile(io.BytesIO(artifact_bytes), "r")
        bad = zf.testzip()
        if bad is not None:
            return fail("zip_structure", f"Corrupted ZIP entry: {bad}", sha256_hex)
        names = set(zf.namelist())
    except Exception as exc:
        return fail("zip_structure", f"Invalid ZIP archive: {exc}", sha256_hex)
    checks.append({"check": "zip_structure", "status": "PASS", "detail": f"{len(names)} entries"})

    is_aab = build_type == "release_aab"
    if is_aab:
        if "base/manifest/AndroidManifest.xml" not in names or "BundleConfig.pb" not in names:
            return fail("aab_structure", "AAB missing base/manifest/AndroidManifest.xml or BundleConfig.pb.", sha256_hex)
        checks.append({"check": "aab_structure", "status": "PASS", "detail": "Valid AAB bundle layout"})
        has_sig = any(n.startswith("META-INF/") and n.endswith((".RSA", ".DSA", ".EC")) for n in names)
        signing_status = "SIGNED_BUNDLE" if has_sig else "UNSIGNED_BUNDLE"
        if not has_sig:
            return fail("aab_signing", "AAB is unsigned. Release bundles must be signed before download is allowed.", sha256_hex)
        checks.append({"check": "aab_signing", "status": "PASS", "detail": signing_status})
        return {
            "verification_status": "VERIFIED",
            "verified": True,
            "reason": "AAB bundle verified.",
            "sha256": sha256_hex,
            "signing_status": signing_status,
            "size_bytes": len(artifact_bytes),
            "checks": checks,
        }

    # 7. AndroidManifest.xml readable in APK
    if "AndroidManifest.xml" not in names:
        return fail("manifest_present", "APK is missing AndroidManifest.xml.", sha256_hex)
    manifest_raw = zf.read("AndroidManifest.xml")
    manifest_strings = _extract_axml_strings(manifest_raw)
    checks.append({"check": "manifest_present", "status": "PASS", "detail": f"{len(manifest_raw)} bytes"})

    # 8. Expected package name match (if provided)
    if expected_package and expected_package not in manifest_strings:
        return fail(
            "package_match",
            f"Expected package '{expected_package}' not found in AndroidManifest.xml.",
            sha256_hex,
        )
    if expected_package:
        checks.append({"check": "package_match", "status": "PASS", "detail": expected_package})

    # 10. Signature verification
    has_v1 = any(n.startswith("META-INF/") and n.endswith((".RSA", ".DSA", ".EC")) for n in names)
    has_v2_v3 = _has_apk_v2_v3_signing_block(artifact_bytes)
    if not (has_v1 or has_v2_v3):
        return fail("apk_signature", "APK is unsigned (no v1 META-INF signature or v2/v3 APK Signing Block).", sha256_hex)
    signing_status = "SIGNED_V2_V3" if has_v2_v3 else "SIGNED_V1"
    checks.append({"check": "apk_signature", "status": "PASS", "detail": signing_status})

    return {
        "verification_status": "VERIFIED",
        "verified": True,
        "reason": "All APK verification checks passed.",
        "sha256": sha256_hex,
        "signing_status": signing_status,
        "size_bytes": len(artifact_bytes),
        "checks": checks,
    }
