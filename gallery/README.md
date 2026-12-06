# Galeria Android por commit

A galeria renderiza os componentes usados pelo app. O APK de depuração tem uma atividade de captura que injeta valores fictícios fixos nas telas, diálogos e serviços de apresentação. Ela usa a configuração de navegação do app e os widgets Glance são exibidos em um AppWidgetHost real. As solicitações de permissões usam os diálogos do Android. O dispositivo virtual usa Android 15, português do Brasil, 1080 × 2400 em retrato ou 2400 × 1080 em paisagem e densidade de 360 dpi. Os dados usam 05/12/2024 e semente 724. O app não tem login nem perfis.

O inventário registra identificador, fluxo, arquivos associados e cenários. Toda captura tem um marcador esperado na árvore de acessibilidade. O pipeline recusa PNG ausente, tamanho incorreto, checksum divergente, fonte inexistente ou SHA divergente do Git. O inventário é comparado às seções reais e aos componentes do manifesto.

## Executar localmente

1. Use JDK 17, Gradle 8.11.1, SDK 35 e um emulador descartável com imagem Google APIs do Android 35. Os comandos configuram o emulador e substituem o APK de teste.
2. Na raiz do checkout, rode `gradle :app:assembleDebug` e `bash gallery/emulator.sh` com Python 3 e `adb` no PATH. Use `CAPTURE_ORIENTATION=landscape bash gallery/emulator.sh` para capturar em paisagem. Use uma pasta de saída limpa e reinstale o APK em um emulador descartável para repetir as permissões. O script reinicia o emulador para fixar o idioma.
3. Abra `gallery-output/manifest.json` e os PNGs em `gallery-output/png/`. Para conferir apenas o inventário, rode `python3 gallery/capture.py --check-inventory`.

Para pré-visualizar a galeria, rode `python3 gallery/publish.py gallery-output gallery/site gallery-preview` e `python3 -m http.server 8765 --directory gallery-preview`. Abra `http://localhost:8765`. O link direto usa `?commit=SHA_COMPLETO` e aceita `&orientation=landscape`. Commits antigos mantêm as capturas em retrato.

## Adicionar uma tela ou um estado

1. Inclua a tela ou o cenário em `inventory.json` com o identificador, fluxo, fontes e um texto ou identificador de acessibilidade esperado.
2. Adicione o cenário à atividade de captura em `app/src/debug/`. Renderize o mesmo componente da versão de produção. Represente carregamento, erro, vazio e sucesso quando forem visualmente distintos.
3. Execute a captura e confira o resultado. O CI lista os pares tela/cenário que faltarem.

## Publicação

PRs, pushes em main e acionamentos manuais geram artifacts depois de validar e combinar as duas orientações. Em PRs, o manifesto registra o SHA do checkout usado pelo workflow, que pode ser o commit de merge de teste do GitHub. Pushes e execuções manuais em main alimentam o acervo da branch `screenshots-history`. Cada SHA tem sua própria pasta. Os arquivos do acervo vêm do commit renderizado, e a publicação usa o conteúdo já acumulado nessa branch.

Em **Settings → Pages**, selecione **GitHub Actions** como fonte. O workflow `Publicar galeria Android` entrega o acervo acumulado. Pode ser reexecutado manualmente para recuperar apenas a publicação. Um teste no Chromium verifica dois commits, seções recolhíveis, orientação, links diretos, abertura das imagens e o estado de commit sem capturas.

## Reutilizar a interface

Os arquivos estáticos em `gallery/site/` usam um tema em preto e branco e leem o catálogo `index.json` e os manifestos por SHA. O nome do repositório vem de `repo` em cada manifesto. Ao reutilizar a interface, mantenha esse formato de dados e adapte o inventário e a captura ao novo aplicativo.
