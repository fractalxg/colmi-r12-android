# COLMI R12 Android

App Android em Kotlin para consultar as leituras do COLMI R12 via Bluetooth Low Energy. Compatível com Android 8 ou superior.

Baixe o APK em [Releases](https://github.com/fractalxg/colmi-r12-android/releases). Abra o app, toque em **Buscar anéis**, selecione seu R12 e escolha uma leitura no painel. Se o QRing estiver conectado ao anel, desconecte-o antes do teste.

## Navegação

Escolha uma das três abas e selecione uma seção para ver seus controles.

| Aba | Seções |
| --- | --- |
| Saúde | Medições ao vivo e Histórico do anel |
| Atividade | Atividade e descanso e Treinos |
| Anel | Dispositivo (bateria e acelerômetro), Coleta automática, Gestos e toque e Inatividade (ocorrências de sincronização) |

Em **Atividade → Atividade e descanso**, o cartão de passos mostra os 15 minutos com mais passos registrados e a média dos batimentos medidos nesse intervalo. Em caso de empate, aparece o primeiro intervalo. O resumo exige que os últimos históricos de passos e batimentos do anel selecionado tenham a mesma data e que haja pelo menos uma medição válida no intervalo. A quantidade de medições ajuda a avaliar a cobertura.

## Recursos

- **Medições ao vivo** de frequência cardíaca e SpO₂ com o anel no dedo.
- **Atividade e descanso** com passos, distância, calorias estimadas e noites registradas.
- **Histórico** com batimentos, SpO₂, estresse e HRV disponíveis no anel.
- **Dispositivo** com bateria e eixos brutos do acelerômetro.

O app lembra o anel escolhido e consulta automaticamente a bateria e os registros ao abrir e em intervalos de cinco minutos enquanto o painel está ativo. Também é possível tocar em **Sincronizar agora**. O painel também lista anéis compatíveis já pareados ou conectados via GATT quando o Android fornece seus nomes.

Para sincronizar com o app fechado, selecione **Sincronizar em segundo plano** e permita notificações. Enquanto o serviço estiver ativo, ele tenta ler os registros a cada cinco minutos. A notificação tem a ação **Parar**. O Android pode atrasar tentativas em repouso ou encerrar o serviço. Após uma parada forçada ou reinício do celular, abra o app novamente.

Na tela **Meu anel**, a engrenagem abre **Aparência**. Escolha Lavanda, Coral, Oceano, Pistache ou Ameixa escura. A seleção fica salva e é aplicada ao painel e aos widgets já adicionados.

No menu de widgets do Android, procure **COLMI R12 · Mini** (1 × 1), **Bateria** (2 × 1) ou **Resumo** (4 × 2). O Mini vem com a bateria selecionada. Em **Aparência → Leitura do widget 1 × 1**, você pode escolher pulso ou passos do dia. O traço indica que ainda não há leitura para exibir. Os widgets exibem as leituras salvas no celular e abrem o painel ao toque. As medições ao vivo ainda são iniciadas pelos botões correspondentes. Históricos dependem de dados já coletados e das funções habilitadas no firmware do anel.

**Treinos** registra as sessões iniciadas pelo painel, com duração e BPM médio e máximo quando há amostras. Mantenha o app aberto durante a sessão. A consulta de sessões gravadas pelo QRing depende de um formato de dados específico do firmware.

Os cartões de atividade, batimentos, estresse e HRV permitem consultar hoje e os seis dias anteriores. Sono mostra a sequência de estágios e SpO₂ detalha os registros por hora. Em **Coleta automática**, as alterações são relidas no anel para confirmar o valor salvo.

O painel e seus diálogos usam Jetpack Compose com Material 3. Os widgets usam Jetpack Glance e exibem os mesmos dados salvos no celular.

## Atualizações

Ao abrir, o app consulta a versão estável mais recente no GitHub. Para repetir a consulta, toque no botão de **Configurações → Atualizações → Verificar atualizações**. A versão instalada aparece também no rodapé. Toque em **Atualizar** no rodapé ou nas configurações para baixar. Se ativar notificações, tocar no aviso também inicia o download.

O app confere o tamanho, o identificador, a versão e a assinatura do arquivo antes de abrir o instalador. Na primeira vez, o Android pode pedir permissão para instalar apps desta fonte. Autorize o COLMI R12 e volte ao app para confirmar a instalação. Se negar, toque em **Atualizar** para tentar novamente. O arquivo fica no cache privado e pode ser reutilizado após nova validação.

Quem usa a v0.8.12 ou anterior precisa instalar a primeira versão com esse recurso pelo GitHub Releases. Para preservar os dados, atualize sobre a instalação de produção existente.

## Compilação e publicação

Com JDK 17, Android SDK 35 e Gradle 8.11.1, rode `gradle :app:assembleDebug`.

Envie uma tag no formato `vMAJOR.MINOR.PATCH` para compilar e publicar o APK:

```sh
git tag v0.8.1
git push origin v0.8.1
```

O APK de teste usa a chave de depuração do runner. Se o Android rejeitar uma atualização por diferença de assinatura, desinstale a versão anterior antes de instalar a nova.

[A referência do protocolo BLE](https://github.com/JakobLeander/colmi-ring) documenta a consulta de bateria do R12.

Outras referências do protocolo incluem [Gadgetbridge](https://gadgetbridge.org/gadgets/wearables/yawell/), [Pulse Layer](https://github.com/wielorzeczownik/pulse-layer) e a [documentação Big Data](https://colmi.puxtril.com/bigdata/).

## Galeria de telas por commit

A [galeria](https://fractalxg.github.io/colmi-r12-android/) mostra capturas por commit, agrupadas por tela, com opções de retrato e paisagem. Consulte o [inventário versionado](gallery/inventory.json) e as [instruções de captura](gallery/README.md).

## Ideias para próximos cruzamentos

- **Sono e HRV** — comparar a duração do sono com a HRV da manhã seguinte, alinhando as noites pela data de despertar e indicando manhãs sem amostras.
- **Treinos e batimentos** — comparar os batimentos do fim da sessão com os primeiros minutos após o treino, quando houver amostras com horário suficiente para essa comparação.
- **Bateria e sincronização** — mostrar a última carga conhecida e o horário da leitura ao lado de cada falha, sem presumir que a bateria causou a falha.
