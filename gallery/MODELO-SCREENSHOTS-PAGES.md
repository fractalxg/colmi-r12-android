# Modelo reutilizável de galeria de screenshots por commit

Use este modelo para documentar e automatizar capturas de um aplicativo. A interface da galeria é estática, em preto e branco e independente da marca do produto. As imagens mantêm a aparência original do aplicativo.

## Estrutura sugerida

```text
.github/workflows/
  screenshots.yml         # Captura, validação e armazenamento por SHA
  gallery-pages.yml       # Publicação independente no GitHub Pages
gallery/
  inventory.json          # Telas, fluxos, fontes e cenários obrigatórios
  capture.py              # Executa o aplicativo e captura cenários
  merge.py                # Valida e combina as orientações
  publish.py              # Atualiza o índice e preserva o acervo existente
  site/
    index.html
    gallery.css
    gallery.js
  site-test.cjs           # Teste de navegação no navegador
  README.md               # Instruções específicas do aplicativo
```

No Android, os dados de teste podem ser injetados por uma atividade no source set `app/src/debug/`, usando os mesmos componentes de produção. Para web ou desktop, substitua esse mecanismo pelo executor de testes da plataforma e preserve o contrato de saída.

## Inventário

Registre um identificador estável por tela. Inclua rotas, diálogos, widgets e etapas de fluxos, inclusive telas condicionadas por login, perfil, permissões ou hardware quando existirem. Registre os estados visualmente distintos que o app realmente apresenta.

```json
{
  "schema": 1,
  "locale": "pt-BR",
  "theme": "claro",
  "viewport": { "width": 1080, "height": 2400, "density": 360 },
  "fixture": { "seed": 724, "date": "2024-12-05" },
  "screens": [
    {
      "id": "dashboard",
      "title": "Painel",
      "flow": "Início / Painel",
      "sources": ["app/src/main/java/com/exemplo/Dashboard.kt"],
      "scenarios": [
        { "id": "empty", "expect": "Nenhum registro" },
        { "id": "success", "expect": "Registros de hoje" }
      ]
    }
  ]
}
```

Use `expect` como marcador de acessibilidade para confirmar que a tela esperada está aberta antes de capturar. Defina o que fica fora do escopo, como páginas de terceiros ou interfaces do sistema que o produto não controla. Quando houver uma lista de rotas ou componentes no código, compare-a ao inventário no CI.

## Captura determinística

1. Faça checkout do código que será renderizado e obtenha o SHA com `git rev-parse HEAD`. Em PRs, documente se o checkout é o SHA da branch ou o commit de merge de teste.
2. Fixe versão do emulador ou navegador, idioma, tema, dimensões, densidade e escala de fonte. Use dados fictícios com semente e data de referência fixas.
3. Simule APIs, sessão de login e hardware quando necessário. Use o componente real da aplicação. Isole permissões e estado entre cenários. Evite contas reais, credenciais e dados pessoais.
4. Faça capturas reais em retrato e paisagem se as duas orientações forem suportadas. Use resolução e orientação declaradas no inventário ou na configuração de captura.
5. Grave `png/<orientação>/<tela>/<cenário>.png` e um `manifest.json`. Associe cada PNG à tela, ao cenário, à orientação e ao SHA-256 da imagem.
6. Antes de publicar o artifact final, valide os pares obrigatórios para cada orientação, as dimensões dos PNGs, os checksums e o SHA. Uma falha deve informar exatamente a tela, o cenário e a orientação. Guarde diagnósticos em um artifact separado.

## Contrato da galeria

```text
index.json                         # Lista de { sha, subject, date }
commits/<SHA>/manifest.json        # Metadados e capturas daquele commit
commits/<SHA>/png/…                # Imagens assinadas pelo checksum do manifesto
```

O manifesto contém `schema`, `sha`, `subject`, `date`, `repo` no formato `dono/repositório`, `inventory` e `captures`. Cada item de `captures` tem `screen`, `scenario`, `orientation`, `image` e `sha256`. Se o projeto mantiver uma listagem de arquivos para auditoria, use um campo opcional `files`. A interface não depende desse campo.

A galeria oferece seleção de commit, grupos recolhíveis por tela, ampliação e orientação. O link compartilhável usa `?commit=SHA_COMPLETO&orientation=landscape`. Para snapshots antigos que não incluem `orientation`, interprete a imagem como retrato. Mostre uma mensagem quando faltar um commit publicado ou sua orientação.

## GitHub Actions e Pages

| Etapa | Gatilho | Resultado |
|---|---|---|
| Capturar e validar | Pull request, push na branch principal e execução manual | Artifacts por orientação e artifact final com o manifesto combinado. |
| Armazenar | Execução validada na branch principal | Acrescenta o SHA a uma branch de acervo, como `screenshots-history`, e atualiza `index.json`. |
| Publicar | Após armazenar, após alterar o site ou por execução manual | Envia ao Pages o acervo acumulado com a interface atual. |

### Configuração

- Ative **Settings → Pages → Build and deployment → GitHub Actions**.
- Trabalhos de captura só precisam de leitura. Restrinja `contents: write` ao trabalho que atualiza a branch de acervo. No deploy, conceda `contents: read`, `actions: read`, `pages: write` e `id-token: write`. Execute a publicação apenas a partir da branch confiável.
- Armazene cada commit em uma pasta própria. Preserve as pastas dos SHAs já publicados e use push sem força, com nova tentativa em caso de concorrência. O artifact do Actions tem retenção limitada. A branch de acervo mantém o histórico publicado.
- No deploy, faça checkout da branch de acervo e, separadamente, da **branch principal atual**. Aplique os arquivos de `gallery/site/` da branch principal sobre o acervo antes do upload. Assim, uma captura antiga que terminar depois continua apontando para o tema mais recente.
- Use um nome por tentativa para o artifact do Pages, como `github-pages-${{ github.run_attempt }}`. Passe o mesmo nome ao upload e ao deploy. Confirme pela API do Actions que o artifact exato já aparece antes de chamar o deploy. Permita repetir a publicação sem regenerar as imagens.
- Serialize os deploys com um grupo de concorrência. Mantenha os templates de publicação separados das permissões de PRs, especialmente os vindos de forks.

## Verificação e manutenção

- **Local.** Rode o aplicativo ou emulador descartável, execute o coletor para cada orientação, valide e combine os manifestos. Monte uma prévia com o site e o acervo e sirva o diretório com `python3 -m http.server 8765 --directory gallery-preview`.
- **Teste de navegação.** Abra dois SHAs diferentes, confira o link direto, expanda um grupo, troque a orientação, abra um PNG e teste um SHA sem captura. Confira também o layout em desktop e celular.
- **Nova tela.** Atualize o inventário e os dados de simulação, execute o coletor e confira o PNG gerado. O CI deve falhar se faltar um cenário obrigatório.
- **Novo projeto.** Ajuste os gatilhos, comandos de build, identificador do app, executor de captura e inventário. Preencha `repo` com o repositório de origem. A identidade visual em `site/` pode ser copiada integralmente.

## Implementação de referência

- [Captura, validação e armazenamento](https://github.com/fractalxg/colmi-r12-android/blob/42168e59fb1eaeb5d139918b401e1cad08451018/.github/workflows/screenshots.yml)
- [Publicação independente no Pages](https://github.com/fractalxg/colmi-r12-android/blob/42168e59fb1eaeb5d139918b401e1cad08451018/.github/workflows/gallery-pages.yml)
- [Interface estática em preto e branco](https://github.com/fractalxg/colmi-r12-android/tree/42168e59fb1eaeb5d139918b401e1cad08451018/gallery/site)
