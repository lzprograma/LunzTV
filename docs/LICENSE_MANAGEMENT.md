# Gerenciamento de licenças LunzTV

## Regra de segurança

O aplicativo Android contém somente a chave pública. A chave privada **nunca** deve ser incluída no APK, no código-fonte versionado, em logs ou em mensagens. Quem extrair o APK consegue extrair qualquer segredo embutido nele.

## Criar o par de chaves

Requisitos: Python 3.10+ e OpenSSL disponível no PATH.

Na raiz do repositório:

```bash
python3 scripts/lunztv_license.py init
```

O comando:
- cria uma chave RSA de 3072 bits em `~/.config/lunztv/license-private.pem` (permissões restritas quando suportadas);
- atualiza `LicenseKeys.kt` com a chave pública correspondente;
- não sobrescreve uma chave privada existente.

Faça pelo menos um backup offline e protegido da chave privada. Versione a alteração de `LicenseKeys.kt`, mas **nunca** a chave privada.

## Gerar uma licença de 30 dias

```bash
python3 scripts/lunztv_license.py sign --kind MONTHLY --days 30
```

Licença permanente:

```bash
python3 scripts/lunztv_license.py sign --kind PERMANENT
```

O token impresso usa o formato já validado pelo app: `base64url(payload).base64url(signature)`, com assinatura RSA/SHA-256 compatível com `SHA256withRSA` do Android.

## Rotacionar uma chave perdida ou comprometida

```bash
python3 scripts/lunztv_license.py init --rotate
```

A chave anterior é preservada com sufixo de backup local, uma nova chave é gerada e `LicenseKeys.kt` é atualizado. **Todos os tokens assinados pela chave pública anterior deixam de validar**; publique uma nova versão do app antes de emitir licenças com a chave nova.

## Operação recomendada

- Mantenha a chave privada em armazenamento offline criptografado, com backup redundante.
- Restrinja o acesso à máquina/conta que assina licenças.
- Não coloque a chave privada em GitHub Actions, a menos que exista uma necessidade operacional real; se usar CI, prefira um secret protegido e acesso mínimo.
- O keystore de assinatura do APK (`OPENSTREAM_KEYSTORE_*`) é independente da chave RSA de licenças.
- O formato atual é offline: não oferece revogação remota nem proteção forte contra adulteração do relógio do dispositivo.
