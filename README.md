# COLMI R12 Android

App Android em Kotlin para consultar bateria, passos do dia e frequência cardíaca ao vivo do anel COLMI R12 por Bluetooth Low Energy. Compatível com Android 8 ou superior.

Baixe o APK em [Releases](https://github.com/fractalxg/colmi-r12-android/releases). Abra o app, toque em **Buscar anéis** e selecione seu R12. Se o QRing estiver conectado ao anel, desconecte-o antes do teste.

Use **Medir batimentos** com o anel no dedo. O app mostra as leituras recebidas por até 45 segundos. Você pode terminar antes com **Encerrar medição**. **Consultar passos** lê os registros do dia segundo o relógio do anel.

## Compilação e publicação

Com JDK 17, Android SDK 35 e Gradle 8.11.1, rode `gradle :app:assembleDebug`.

Envie uma tag no formato `vMAJOR.MINOR.PATCH` para compilar e publicar o APK:

```sh
git tag v0.2.1
git push origin v0.2.1
```

O APK de teste usa a chave de depuração do runner. Se o Android rejeitar uma atualização por diferença de assinatura, desinstale a versão anterior antes de instalar a nova.

[A referência do protocolo BLE](https://github.com/JakobLeander/colmi-ring) documenta a consulta de bateria do R12.
