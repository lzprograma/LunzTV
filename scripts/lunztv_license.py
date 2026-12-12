#!/usr/bin/env python3
"""Issue signed LunzTV licenses using ECDSA P-256 (no RSA)."""

from __future__ import annotations

import argparse
import base64
import json
import os
import time
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

ROOT = Path(__file__).resolve().parents[1]
KOTLIN_KEYS = ROOT / "app/src/main/java/com/ivor/openstream/data/license/LicenseKeys.kt"
DEFAULT_PRIVATE_KEY = Path.home() / ".config" / "lunztv" / "lunz_private.pem"


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).decode("ascii").rstrip("=")


def private_path(value: str | None) -> Path:
    return Path(value).expanduser() if value else DEFAULT_PRIVATE_KEY


def write_public_key(public_key: ec.EllipticCurvePublicKey) -> str:
    der = public_key.public_bytes(
        encoding=serialization.Encoding.DER,
        format=serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    encoded = base64.b64encode(der).decode("ascii")
    KOTLIN_KEYS.parent.mkdir(parents=True, exist_ok=True)
    KOTLIN_KEYS.write_text(
        "package com.ivor.openstream.data.license\n\n"
        "/** Generated LunzTV ECDSA P-256 public key. */\n"
        "internal object LicenseKeys {\n"
        f'    const val PUBLIC_KEY_B64 = "{encoded}"\n'
        "}\n",
        encoding="utf-8",
    )
    return encoded


def init(args: argparse.Namespace) -> None:
    path = private_path(args.private_key)
    if path.exists() and not args.rotate:
        raise SystemExit(
            f"Já existe uma chave em {path}. Use --rotate apenas se quiser "
            "invalidar todas as licenças emitidas pela chave anterior."
        )

    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists():
        backup = path.with_name(path.name + ".backup-" + datetime.now().strftime("%Y%m%d-%H%M%S"))
        path.replace(backup)
        print(f"Chave anterior guardada em: {backup}")

    private_key = ec.generate_private_key(ec.SECP256R1())
    path.write_bytes(private_key.private_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    ))
    try:
        path.chmod(0o600)
    except OSError:
        pass

    public_b64 = write_public_key(private_key.public_key())
    print("Par ECDSA P-256 criado.")
    print(f"Chave privada: {path} (NÃO enviar ao GitHub nem incluir no APK)")
    print(f"Chave pública instalada em: {KOTLIN_KEYS}")
    print(f"PUBLIC_KEY_B64={public_b64}")
    print("Faça backup offline da chave privada. Recompile e distribua o app após qualquer rotação.")


def generate(args: argparse.Namespace) -> None:
    path = private_path(args.private_key)
    if not path.is_file():
        raise SystemExit(f"Chave privada não encontrada: {path}. Baixe/instale a chave de emissão ou execute init.")

    private_key = serialization.load_pem_private_key(path.read_bytes(), password=None)
    if not isinstance(private_key, ec.EllipticCurvePrivateKey):
        raise SystemExit("A chave privada não é uma chave EC compatível.")
    if not isinstance(private_key.curve, ec.SECP256R1):
        raise SystemExit("A curva da chave precisa ser P-256.")

    if args.type == "MONTHLY":
        if not 1 <= args.days <= 3650:
            raise SystemExit("--days precisa estar entre 1 e 3650.")
        expires = int((datetime.now(timezone.utc) + timedelta(days=args.days)).timestamp() * 1000)
    else:
        expires = 0

    payload = {
        "version": 1,
        "type": args.type,
        "expires": expires,
        "id": args.license_id or uuid.uuid4().hex,
    }
    if not payload["id"] or any(c.isspace() for c in payload["id"]):
        raise SystemExit("O ID não pode ser vazio nem conter espaços.")

    payload_bytes = json.dumps(payload, sort_keys=True, separators=(",", ":")).encode("utf-8")
    signature = private_key.sign(payload_bytes, ec.ECDSA(hashes.SHA256()))
    token = "lunz-" + b64url(payload_bytes) + "." + b64url(signature)

    print(token)
    print(f"Tipo: {args.type}")
    print(f"ID: {payload['id']}")
    print(f"Validade: {args.days} dias" if args.type == "MONTHLY" else "Validade: permanente")


def main() -> None:
    parser = argparse.ArgumentParser(description="Gerador oficial de licenças LunzTV (ECDSA P-256).")
    sub = parser.add_subparsers(dest="command", required=True)

    p_init = sub.add_parser("init", help="Gera novo par e atualiza a chave pública Kotlin.")
    p_init.add_argument("--private-key", help="Destino da chave privada.")
    p_init.add_argument("--rotate", action="store_true", help="Rotaciona a chave e invalida licenças antigas.")
    p_init.set_defaults(func=init)

    p_gen = sub.add_parser("generate", help="Gera uma licença assinada.")
    p_gen.add_argument("--private-key", help="Caminho alternativo da chave privada.")
    p_gen.add_argument("--type", choices=("MONTHLY", "PERMANENT"), required=True)
    p_gen.add_argument("--days", type=int, default=30)
    p_gen.add_argument("--license-id", help="ID personalizado opcional.")
    p_gen.set_defaults(func=generate)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
