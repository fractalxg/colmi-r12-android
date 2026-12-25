# COLMI R12 Android

Consulte o anel COLMI R12 pelo Bluetooth Low Energy, acompanhe o histórico no celular e registre treinos. O app funciona no Android 8 ou superior.

[Baixar a versão estável](https://github.com/fractalxg/colmi-r12-android/releases/latest) · [Ver a galeria de telas](https://fractalxg.github.io/colmi-r12-android/)

## Primeira conexão

1. Instale o APK da versão estável, ative o Bluetooth e aproxime o anel do celular. Se o QRing estiver conectado ao anel, desconecte-o.
2. Abra **Meu anel**, toque em **Buscar anéis** e conceda as permissões solicitadas para a busca. O Android pode pedir acesso à localização em versões anteriores ao Android 12.
3. Selecione o R12 e toque em **Sincronizar agora** para consultar os registros disponíveis. O app lembra o anel escolhido e também pode listar dispositivos compatíveis já pareados ou conectados quando o Android informa seus nomes.

## Check-up na tela inicial

Abrir o painel ou selecionar o R12 exibe as leituras salvas, sem iniciar a sincronização completa. Com o anel firme no dedo, toque em **Iniciar check-up** e mantenha o app em primeiro plano. O app mede primeiro o pulso e depois a SpO₂. A tela indica a etapa em andamento e permite cancelar. Se apenas uma medida chegar, o resultado aparece como parcial. O histórico do assistente guarda o último check-up do dia com pelo menos uma leitura válida.

Para importar sono, atividade e outras medições já registradas pelo anel, use **Sincronizar agora**. Essas consultas são independentes do check-up.

## Perguntas sobre o histórico

1. Na tela inicial, toque em **Perguntar ao histórico**. Você pode consultar a prévia local sem configurar o assistente.
2. Toque em **Ver análise local sem enviar**. Escolha hoje ou os últimos 7, 14 ou 30 dias. Filtre por sono e passos, pulso e SpO₂, HRV e estresse ou check-ups. **Tudo** reúne esses grupos.
3. Abra **Comparações e tendências** para ler a análise calculada no aparelho e **Revisar dados** para conferir os registros diários. A opção **Análise pessoal** vem ativada. Desative-a se preferir enviar apenas os resumos diários como dados do anel.
4. Para fazer perguntas, cadastre uma chave pessoal da [API de IA](https://ai.google.dev/gemini-api/docs/api-key) e toque em **Salvar chave**. Use o ícone de chave no topo do chat para substituí-la ou removê-la.
5. Autorize o envio ao Google e toque em uma pergunta rápida para enviá-la imediatamente. Para escrever uma pergunta própria, use o campo no rodapé e a seta de envio.

O chat começa sem anexos e sem busca. Na cota gratuita, use perguntas gerais sem dados sensíveis. A análise local continua disponível e o assistente não vê esse painel. Para uma análise personalizada, confira os termos do plano antes de ativar **Incluir histórico do anel**.

O assistente pode explorar hipóteses, exceções e fatores que você descreve na conversa. Ele adapta o formato à pergunta. **Pesquisar na web** permite consultar fontes externas e exibe os links retornados quando disponíveis. No [modelo utilizado](https://ai.google.dev/gemini-api/docs/pricing#gemini-3.1-flash-lite), a busca requer faturamento e pode gerar custos. O Google retém perguntas, contexto e respostas da busca por 30 dias conforme [os termos](https://ai.google.dev/gemini-api/terms#grounding-with-google-search).

### Como interpretar a análise pessoal

Os cálculos usam o histórico local do anel selecionado. Cada dia com dados tem o mesmo peso. A cobertura aparece por medida, porque o anel pode registrar passos em um dia sem registrar sono. Dias ausentes ficam fora do cálculo. Hoje pode estar incompleto, especialmente para totais de passos.

| Resultado | Como o app calcula |
| --- | --- |
| Referência individual | Mediana dos valores diários nos 30 dias anteriores ao início da seleção. Exige pelo menos 7 dias com registros daquela medida. |
| Comparação de períodos | Média da seleção e média do intervalo imediatamente anterior de mesma duração. Hoje é comparado com ontem. Sete dias são comparados com os sete anteriores. |
| Diferença | Média atual menos a média anterior ou a mediana pessoal, na unidade da medida. Para SpO₂, a diferença é em pontos percentuais. |
| Tendência | Inclinação de uma reta ajustada por mínimos quadrados a pelo menos 3 dias com registros. Usa a distância real entre as datas e mostra a variação estimada por dia. |
| Correlação | Coeficiente de Pearson de −1 a +1, com pelo menos 5 datas em comum e variação nas duas medidas. O painel informa quantos dias entraram no cálculo. |

O app relaciona sono com passos, pulso, HRV e estresse, além de HRV com estresse e pulso com SpO₂ mínima. Os check-ups usam o último registro válido de cada dia e formam um par separado de pulso e SpO₂. O filtro de assunto limita as medidas usadas. Selecione **Tudo** para cruzar assuntos.

O painel também compara médias de segunda a sexta e de sábado a domingo, excluindo hoje e exigindo ao menos dois dias por grupo. Passos e estresse são cruzados com o sono registrado na data seguinte, com pelo menos cinco pares válidos.

Uma correlação positiva indica que os valores tendem a subir ou cair juntos. Uma negativa indica variação em sentidos opostos. Os resultados são exploratórios, sobretudo com poucos dias. Eles não demonstram causa, significância estatística ou condição clínica. A referência descreve seu histórico pessoal.

### Memória e controle dos dados

Para continuar uma conversa, pergunte “Como meu pulso mudou em relação à semana anterior?” e depois “E como isso se compara à minha referência?”. O app inclui até **quatro pares anteriores de pergunta e resposta** bem-sucedidos na próxima consulta. Para consultas que usaram a busca, apenas a pergunta volta ao contexto. Alterar o envio de histórico ou a busca reinicia a conversa. As respostas anteriores ajudam a interpretar a pergunta. Os registros selecionados continuam sendo a fonte das medições.

**Limpar conversa** apaga as mensagens da sessão e retira a autorização de envio. Fechar o chat, trocar o anel, o período ou o assunto, alterar a chave ou ligar e desligar a análise também reinicia a conversa. O app não salva as mensagens em disco. Limpar a sessão não apaga dados já enviados ao provedor.

Cada envio inclui a pergunta e o contexto recente. Somente **Incluir histórico do anel** anexa os resumos diários selecionados. Com a análise ativada, inclui também as estatísticas exibidas em **Comparações e tendências**, com agregados dos períodos anteriores. O resumo exclui o endereço Bluetooth, o nome do anel e as amostras individuais dos históricos automáticos.

**Privacidade** — Dados do anel podem ser sensíveis. [Os termos do Google](https://ai.google.dev/gemini-api/terms) orientam a não enviar dados pessoais, confidenciais ou sensíveis aos serviços gratuitos. Use uma conta e um plano adequados e confira a cobrança antes do envio. Evite incluir identificadores na pergunta. As respostas podem conter erros e não substituem orientação médica.

## Onde encontrar cada função

Escolha uma aba e depois uma seção. Os controles da seção selecionada aparecem logo abaixo.

| Aba | Seção | O que você pode fazer |
| --- | --- | --- |
| Saúde | Medições ao vivo | Com o anel no dedo, iniciar uma medição de frequência cardíaca ou oxigênio no sangue (SpO₂). |
| Saúde | Histórico do anel | Consultar batimentos, SpO₂, estresse e variabilidade da frequência cardíaca (HRV). |
| Atividade | Atividade e descanso | Ver passos, distância, calorias estimadas, noites registradas e estágios do sono. |
| Atividade | Treinos | Registrar caminhada, corrida, ciclismo ou outra atividade e rever sessões salvas. |
| Anel | Dispositivo | Consultar a bateria e seu histórico ou acompanhar o acelerômetro ao vivo. |
| Anel | Coleta automática | Consultar e ajustar as medições automáticas de batimentos, SpO₂ e estresse. O app relê cada ajuste no anel para confirmar o valor salvo. |
| Anel | Gestos e toque | Calibrar um gesto, contar ativações e testar os eventos de toque recebidos pelo Android. |
| Anel | Inatividade | Consultar por data as ocorrências da sincronização, como respostas vazias, consultas sem resposta e leituras da bateria durante a carga. |

### Histórico e gráficos

Nos cartões de atividade, batimentos, estresse e HRV, escolha hoje ou um dos seis dias anteriores para consultar o anel. O histórico de SpO₂ detalha as leituras por hora. O gráfico do sono mostra os períodos acordado e em sono leve, profundo e REM, conforme os dados disponíveis no anel.

Use **Histórico salvo** para consultar por data os registros já importados para o celular. A disponibilidade de novas leituras depende do firmware e da coleta habilitada no anel.

### Passos e batimentos no mesmo intervalo

Em **Atividade → Atividade e descanso**, o cartão de passos destaca o intervalo de 15 minutos com mais passos e mostra a média dos batimentos e o número de medições nesse período. Em caso de empate, aparece o primeiro intervalo.

Se o resumo não aparecer, sincronize os históricos de atividade e batimentos. Os registros mais recentes dos dois históricos precisam ser do mesmo dia e do mesmo anel. O intervalo de pico precisa ter passos e pelo menos uma medição cardíaca válida.

### Treinos

Em **Atividade → Treinos**, toque em **Iniciar treino**, escolha a modalidade e mantenha o app aberto durante a sessão. Toque em **Encerrar treino** ao terminar. Em **Ver sessões salvas**, consulte a duração e, quando houver amostras, a frequência cardíaca média e máxima. A lista reúne os treinos iniciados neste app.

### Acelerômetro, gestos e toque

- **Anel → Dispositivo** — toque em **Iniciar leitura** para ver os valores brutos de X, Y e Z, a trajetória no plano escolhido e a taxa de envio das amostras.
- **Anel → Gestos e toque** — inicie a leitura e aguarde a medição da taxa de envio. Ajuste o tempo parado e a janela do gesto, toque em **Calibrar gesto** e mantenha a orientação do anel. O teste reconhece um gesto por vez e registra as ativações apenas nessa tela.
- Para testar o toque, ative o modo de toque no anel, se disponível, e selecione **Ouvir toque do anel**. O painel mostra os eventos de tecla que o Android encaminhar à tela.

## Sincronização

**Sincronizar agora** consulta bateria, atividade, batimentos, SpO₂, sono, estresse e HRV. Use **Parar sincronização** para interromper a consulta.

Para continuar com o painel fechado, toque em **Configurações → Sincronizar em segundo plano** e permita notificações. O serviço tenta sincronizar a cada cinco minutos. Para interrompê-lo, use **Parar** na notificação ou **Desativar sincronização em segundo plano** nas configurações. O Android pode atrasar as tentativas em repouso ou encerrar o serviço. Após uma parada forçada ou reinício do celular, abra o app novamente.

## Configurações e widgets

O app e os widgets usam o tema único Menta noturna, inspirado no [Fractal Music](https://github.com/fractalxg/fractal-music-android). Na tela **Meu anel**, toque na engrenagem para abrir **Configurações**.

No menu de widgets do Android, procure **COLMI R12 · Mini** (1 × 1), **COLMI R12 · Bateria** (2 × 1) ou **COLMI R12 · Resumo** (4 × 2). Em **Configurações → Leitura do widget 1 × 1**, escolha Bateria, Pulso ou Passos. O Mini começa com a bateria selecionada.

Os widgets exibem as leituras salvas no celular. Um traço indica que ainda não há leitura para exibir. Toque no widget para abrir o painel.

## Atualizações pelo app

A partir da **v0.8.13**, o app verifica automaticamente a versão estável no GitHub ao abrir. A versão instalada aparece no rodapé e em **Configurações**.

1. Para consultar novamente, abra **Configurações → Atualizações → Verificar atualizações**.
2. Quando houver uma versão nova, toque em **Atualizar** nas configurações ou no rodapé. Se as notificações estiverem habilitadas, tocar no aviso também inicia o download. Acompanhe o progresso ou toque em **Cancelar**.
3. Se o Android solicitar autorização para instalar apps desta fonte, permita a instalação pelo COLMI R12 e volte ao app. Confirme a instalação na tela do Android.

O app confere o tamanho do arquivo, o identificador do pacote, a versão e o certificado de assinatura antes de abrir o instalador. Se negar a autorização, toque em **Atualizar** para tentar novamente. O app pode reutilizar o arquivo do cache privado após validá-lo de novo.

**Se você usa a v0.8.12 ou anterior**, baixe o [APK estável mais recente](https://github.com/fractalxg/colmi-r12-android/releases/latest) e instale sobre a versão de produção existente para preservar os dados.

## Tecnologias

| Recurso | Tecnologia | Como o app usa |
| --- | --- | --- |
| Aplicativo Android nativo | Kotlin 2.1.21 e Android SDK | Compatibilidade desde o Android 8 (API 26), com compilação e destino na API 35. |
| Interface e gráficos | Jetpack Compose, Material 3 e Canvas | Exibe as abas, os cartões, as configurações e os gráficos interativos. |
| Comunicação com o R12 | Bluetooth Low Energy (BLE) e GATT | Localiza o anel, envia comandos e recebe medições e históricos pelo protocolo do dispositivo. |
| Histórico local | SQLite via SQLiteOpenHelper | Guarda registros por anel e data, incluindo leituras de bateria e ocorrências da sincronização. |
| Preferências e últimas leituras | SharedPreferences e JSON | Mantém o anel selecionado, a preferência do widget Mini, as últimas leituras e as sessões de treino. |
| Sincronização em segundo plano | Serviço Android em primeiro plano e notificações | Executa consultas periódicas com o painel fechado e oferece a ação de parar o serviço. |
| Widgets | Jetpack Glance | Exibe os dados locais nos três formatos da tela inicial do Android. |
| Atualização do painel | Kotlin StateFlow e Compose | Avisa o painel quando o histórico local muda para que os cartões sejam atualizados. |
| Análise pessoal | Kotlin, java.time e estatística descritiva | Agrupa leituras por data e calcula medianas, médias, regressão linear e correlação de Pearson no celular. |
| Memória da conversa | Estado do Jetpack Compose e JSON | Mantém as mensagens em memória e envia até quatro interações anteriores com os papéis de usuário e assistente. |
| Perguntas sobre o histórico | API de IA, HTTPS e Android Keystore | Resume os dados no celular e usa a API generateContent com chave pessoal cifrada em AES-GCM. |
| Busca e download de versões | Kotlin Coroutines, API REST do GitHub e HTTPS | Consulta o último release estável e baixa o APK fora da thread da interface. |
| Instalação | PackageManager, AndroidX FileProvider e instalador do Android | Verifica o pacote e a assinatura e concede ao instalador acesso de leitura ao APK no cache privado. |
| Testes e distribuição | JUnit 4, Gradle, GitHub Actions, zipalign e apksigner | Executa testes locais, gera o APK e automatiza o alinhamento, a assinatura e a publicação no GitHub Releases. |

As versões das dependências e os níveis de API estão em [app/build.gradle.kts](app/build.gradle.kts). O [manifesto do Android](app/src/main/AndroidManifest.xml) declara as permissões, o serviço de sincronização, os widgets e o provedor de arquivos.

## Compilação e publicação

Com JDK 17, Android SDK 35 e Gradle 8.11.1, execute os testes e gere o APK de depuração com `gradle :app:testDebugUnitTest :app:assembleDebug`.

Para publicar, envie uma tag inédita no formato `vMAJOR.MINOR.PATCH`. O [workflow de publicação](.github/workflows/android.yml) compila o APK, assina com a chave de produção, verifica o certificado e publica o arquivo no GitHub Releases. O APK de depuração usa outra assinatura e não pode atualizar a instalação de produção.

## Referências do protocolo

[A referência do protocolo BLE](https://github.com/JakobLeander/colmi-ring) documenta a consulta de bateria do R12.

Outras referências do protocolo incluem [Gadgetbridge](https://gadgetbridge.org/gadgets/wearables/yawell/), [Pulse Layer](https://github.com/wielorzeczownik/pulse-layer) e a [documentação Big Data](https://colmi.puxtril.com/bigdata/).

## Galeria de telas por commit

A [galeria](https://fractalxg.github.io/colmi-r12-android/) mostra capturas por commit, agrupadas por tela, com opções de retrato e paisagem. Consulte o [inventário versionado](gallery/inventory.json) e as [instruções de captura](gallery/README.md).
