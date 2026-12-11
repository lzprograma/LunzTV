# Licenças LunzTV — ECDSA P-256

O aplicativo verifica licenças offline com ECDSA sobre a curva P-256 e SHA-256. Não usa RSA.

## Arquitetura

- O app Android contém somente a chave pública em `LicenseKeys.kt`.
- O gerador Python mantém a chave privada fora do repositório e do APK.
- Tokens começam com `lunz-` e contêm o payload JSON codificado em Base64URL mais a assinatura ECDSA DER.
- O payload inclui versão, tipo, vencimento em epoch milliseconds e ID individual.

## Dependências

```bash
python -m pip install cryptography
```

## Gerar um novo par de chaves

```bash
python scripts/lunztv_license.py init
```

O comando cria a chave privada em `~/.config/lunztv/lunz_private.pem` e atualiza a chave pública Kotlin. Não versionar a chave privada. Faça backup offline.

**Atenção:** a rotação troca a chave pública do app. Licenças emitidas com a chave anterior deixam de validar nas versões que usam a nova chave. Publique o app atualizado antes de emitir licenças com a nova chave.

## Emitir licenças

```bash
python scripts/lunztv_license.py generate --type MONTHLY --days 30
python scripts/lunztv_license.py generate --type PERMANENT
```

O token resultante tem o formato `lunz-<payload-base64url>.<assinatura-base64url>`.

## Verificação no Android

`LicenseManager.inspect(token)` valida um token antes da ativação e devolve status, tipo, ID e dias restantes. `activate(context, token)` só armazena licenças válidas. `info(context)` recupera os dados da licença ativada.

## Limitações offline

A assinatura impede fabricar ou alterar tokens sem a chave privada. Um app offline não consegue garantir revogação remota nem impedir completamente adulteração do relógio do dispositivo ou modificação do próprio APK. Para essas garantias, seria necessário um serviço de ativação e controles adicionais.
