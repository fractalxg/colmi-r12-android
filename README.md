# COLMI R12 Android

App Android em Kotlin para consultar as leituras do COLMI R12 via Bluetooth Low Energy. Compatível com Android 8 ou superior.

Baixe o APK em [Releases](https://github.com/fractalxg/colmi-r12-android/releases). Abra o app, toque em **Buscar anéis**, selecione seu R12 e escolha uma leitura no painel. Se o QRing estiver conectado ao anel, desconecte-o antes do teste.

- **Medições ao vivo** de frequência cardíaca e SpO₂ com o anel no dedo.
- **Atividade e descanso** com passos, distância, calorias estimadas e noites registradas.
- **Histórico** com batimentos, SpO₂, estresse e HRV disponíveis no anel.
- **Dispositivo** com bateria e eixos brutos do acelerômetro.

As leituras ficam visíveis no painel durante a sessão. Históricos dependem de dados já coletados e das funções habilitadas no firmware do anel.

## Compilação e publicação

Com JDK 17, Android SDK 35 e Gradle 8.11.1, rode `gradle :app:assembleDebug`.

Envie uma tag no formato `vMAJOR.MINOR.PATCH` para compilar e publicar o APK:

```sh
git tag v0.3.1
git push origin v0.3.1
```

O APK de teste usa a chave de depuração do runner. Se o Android rejeitar uma atualização por diferença de assinatura, desinstale a versão anterior antes de instalar a nova.

[A referência do protocolo BLE](https://github.com/JakobLeander/colmi-ring) documenta a consulta de bateria do R12.

Outras referências do protocolo incluem [Gadgetbridge](https://gadgetbridge.org/gadgets/wearables/yawell/), [Pulse Layer](https://github.com/wielorzeczownik/pulse-layer) e a [documentação Big Data](https://colmi.puxtril.com/bigdata/).
