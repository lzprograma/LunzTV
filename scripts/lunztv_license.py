#!/usr/bin/env python3
"""Generate and sign offline LunzTV licenses without putting private keys in Git."""

from __future__ import annotations

import argparse
import base64
import os
import subprocess
import sys
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
KOTLIN_PUBLIC_KEY = ROOT / "app/src/main/java/com/ivor/openstream/data/license/LicenseKeys.kt"
DEFAULT_PRIVATE_KEY = Path.home() / ".config" / "lunztv" / "license-private.pem"


def run_openssl(args: list[str], *, input_bytes: bytes | None = None) -> bytes:
    try:
        result = subprocess.run(
            ["openssl", *args],
            input=input_bytes,
            check=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
    except FileNotFoundError as exc:
        raise RuntimeError("OpenSSL não foi encontrado. Instale o OpenSSL e tente novamente.") from exc
    except subprocess.CalledProcessError as exc:
        detail = exc.stderr.decode("utf-8", errors="replace").strip()
        raise RuntimeError(f"OpenSSL falhou: {detail}") from exc
    return result.stdout


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).decode("ascii").rstrip("=")


def private_key_path(value: str | None) -> Path:
    return Path(value).expanduser() if value else DEFAULT_PRIVATE_KEY


def init_keys(args: argparse.Namespace) -> None:
    private_path = private_key_path(args.private_key)
    if private_path.exists() and not args.rotate:
        raise RuntimeError(
            f"A chave privada já existe em {private_path}. Nada foi sobrescrito. "
            "Use --rotate somente se quiser invalidar as licenças antigas."
        )

    private_path.parent.mkdir(parents=True, exist_ok=True)
    if private_path.exists():
        backup = private_path.with_name(
            private_path.name + ".backup-" + datetime.now().strftime("%Y%m%d-%H%M%S")
        )
        private_path.replace(backup)
        print(f"Chave anterior preservada em: {backup}")

    run_openssl([
        "genpkey", "-algorithm", "RSA",
        "-pkeyopt", "rsa_keygen_bits:3072",
        "-out", str(private_path),
    ])
    try:
        private_path.chmod(0o600)
    except OSError:
        pass

    public_der = run_openssl([
        "pkey", "-in", str(private_path), "-pubout", "-outform", "DER"
    ])
    public_b64 = base64.b64encode(public_der).decode("ascii")
    KOTLIN_PUBLIC_KEY.parent.mkdir(parents=True, exist_ok=True)
    KOTLIN_PUBLIC_KEY.write_text(
        "package com.ivor.openstream.data.license\n\n"
        "/** Generated public key. The private key must remain outside the repository. */\n"
        "internal object LicenseKeys {\n"
        f'    const val PUBLIC_KEY_B64 = "{public_b64}"\n'
        "}\n",
        encoding="utf-8",
    )

    print("Par RSA de 3072 bits criado.")
    print(f"Chave privada (NÃO envie ao Git): {private_path}")
    print(f"Chave pública atualizada em: {KOTLIN_PUBLIC_KEY}")
    print("Faça backup offline da chave privada. Depois, versione somente LicenseKeys.kt.")
    print("A rotação da chave pública invalida tokens assinados pela chave anterior.")


def sign_license(args: argparse.Namespace) -> None:
    private_path = private_key_path(args.private_key)
    if not private_path.is_file():
        raise RuntimeError(
            f"Chave privada não encontrada: {private_path}. Execute primeiro o comando init."
        )

    license_id = args.license_id or uuid.uuid4().hex
    if not license_id or "|" in license_id or any(ch.isspace() for ch in license_id):
        raise RuntimeError("O ID da licença não pode estar vazio, conter espaços ou '|'.")
    if args.kind == "MONTHLY":
        if args.days < 1 or args.days > 3650:
            raise RuntimeError("--days deve estar entre 1 e 3650.")
        expiry_ms = int((datetime.now(timezone.utc) + timedelta(days=args.days)).timestamp() * 1000)
    else:
        expiry_ms = 0

    payload = f"LUNZTV|1|{args.kind}|{expiry_ms}|{license_id}".encode("utf-8")
    signature = run_openssl(
        ["dgst", "-sha256", "-sign", str(private_path)],
        input_bytes=payload,
    )
    token = f"{b64url(payload)}.{b64url(signature)}"
    print(token)


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Gerenciador local de chaves e licenças offline do LunzTV."
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    init_parser = subparsers.add_parser("init", help="Gera um par RSA e atualiza a chave pública Android.")
    init_parser.add_argument("--private-key", help="Caminho da chave privada (padrão: ~/.config/lunztv/license-private.pem).")
    init_parser.add_argument("--rotate", action="store_true", help="Preserva a chave anterior e gera outra; tokens antigos deixam de validar.")
    init_parser.set_defaults(func=init_keys)

    sign_parser = subparsers.add_parser("sign", help="Assina e imprime um token de licença.")
    sign_parser.add_argument("--private-key", help="Caminho da chave privada.")
    sign_parser.add_argument("--kind", choices=("MONTHLY", "PERMANENT"), default="MONTHLY")
    sign_parser.add_argument("--days", type=int, default=30, help="Duração em dias para licença MONTHLY (padrão: 30).")
    sign_parser.add_argument("--license-id", help="ID opcional; um UUID será criado se omitido.")
    sign_parser.set_defaults(func=sign_license)

    args = parser.parse_args()
    try:
        args.func(args)
    except RuntimeError as exc:
        print(f"Erro: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
