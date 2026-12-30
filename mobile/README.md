# MangaVerse para Android

App nativo (Kotlin + Jetpack Compose) **independente**: não precisa do servidor MangaVerse. Ele busca os títulos direto
dos sites usando as **extensões Tachiyomi/Mihon** (repositório Keiyoushi), e guarda biblioteca, progresso, histórico e
downloads no próprio celular.

## Instalar

1. Use `dist/MangaVerse.apk` ou gere de novo:
   ```bash
   ./gradlew :app:assembleRelease
   cp app/build/outputs/apk/release/app-release.apk dist/MangaVerse.apk
   ```
2. Copie o APK para o celular e instale (permita "instalar apps desconhecidos"). Android 8.0 ou mais novo.
3. No app, abra **Explorar → ícone de extensões → Disponíveis** e instale as fontes que você usa (ex.: Manga Livre.to,
   Mugiwaras Oficial, HQ Now!, MangaDex).

## Atualização automática

O app procura versões novas nas **Releases do GitHub** do projeto (`lucas-mcarvalho/mangaverse`, configurável em
`UPDATE_REPO` no `app/build.gradle.kts`): pega a release mais nova que tenha um `.apk` anexado e compara a versão do nome
da tag (ex.: `mobile-v2.3`) com a instalada.

- Ao abrir o app (no máximo a cada 6 h), se houver versão nova, ele baixa e instala sozinho. Dá para desligar em
  **Início → ⚙ Ajustes** (só avisar, ou nem procurar) e procurar na hora pelo botão "Procurar atualização".
- Antes de instalar, o app confere se o APK é do próprio MangaVerse, se é mais novo e se tem a **mesma assinatura**.
- Na primeira vez o Android pede para permitir "Instalar apps desconhecidos" para o MangaVerse e confirmar a
  instalação. A partir do Android 12, depois que o próprio app instalou uma versão, as seguintes podem entrar sem
  pergunta.

## Notificações

Uma verificação em segundo plano (WorkManager, só com internet, a cada 3/6/12/24 h, padrão 6 h) roda mesmo com o app
fechado e avisa:

- **Capítulos novos** dos títulos da biblioteca: uma notificação por título, com a capa. Tocar abre o título.
- **Versão nova do app**: uma vez por versão. Tocar abre o app com a janela de atualização.

No Android 13+ o app pede a permissão de notificações na primeira abertura. Os avisos e o intervalo ficam em
**Início → ⚙ Ajustes → Notificações**.

Para publicar uma versão: aumente `versionCode` e `versionName` em `app/build.gradle.kts`, escreva as novidades em
`ui/WhatsNew.kt` (o app as mostra depois de atualizar) e rode
`./release.sh "notas da versão"` (precisa do `gh` logado). Gere sempre na mesma máquina: o APK é assinado com a chave de
debug dela, e o Android recusa atualizar um app com assinatura diferente.

## Como as extensões funcionam

- A lista vem do repositório do Keiyoushi (`index.json`); dá para trocar ou adicionar repositórios no formato do Mihon
  em Extensões → ajustes.
- Ao instalar, o app baixa o APK da extensão, confere se a assinatura é a do repositório e carrega as classes direto do
  arquivo (como as "extensões privadas" do Mihon). Nada é instalado no sistema.
- Suporta extensions-lib 1.4 a 1.6. A camada de compatibilidade (`eu.kanade.tachiyomi.*`) foi adaptada do
  [Mihon](https://github.com/mihonapp/mihon) (Apache 2.0, ver `LICENSE-mihon.txt`).
- Sites com Cloudflare: o app tenta resolver o desafio sozinho numa WebView invisível. Se o site pedir captcha, use o
  ícone de globo (abre o site no navegador interno, que compartilha os cookies com a extensão).

## Telas

<p>
  <img src="docs/screenshots/inicio.jpg" width="200" alt="Início">
  <img src="docs/screenshots/biblioteca.jpg" width="200" alt="Biblioteca">
  <img src="docs/screenshots/titulo.jpg" width="200" alt="Página do título">
  <img src="docs/screenshots/leitor-dobra.jpg" width="200" alt="Leitor, com a página dobrando">
</p>

- **Abertura:** com o app fechado, o ícone vira o livro da logo, que se abre e mostra o Início. Voltando ao app aberto ela não
  aparece, e por uma notificação ele vai direto ao título. Sem internet, um aviso lembra que os capítulos baixados estão
  prontos para ler.
- **Início:** catálogo da fonte escolhida (toque no nome dela no topo para trocar): continue lendo, **Em alta**,
  **Lançamentos recentes**, **Categorias**, **Populares** e novidades de outras fontes instaladas. "Ver tudo" abre a
  lista completa com rolagem infinita; puxe para baixo para atualizar.
- **Pesquisar:** pesquisa em todas as fontes ao mesmo tempo (ou só nas escolhidas), com pesquisas recentes e atalhos
  para as categorias.
- **Biblioteca:** títulos favoritos com capítulos não lidos, filtro, ordenação e "procurar capítulos novos" em todos. Em
  grade ou em lista.
- **Histórico:** no topo, a obra que você está lendo agora (progresso da obra inteira, Continuar/Próximo capítulo,
  Obra completa, Adicionar à biblioteca e remover do histórico); abaixo, o último capítulo lido de cada título.
  Arraste um título para o lado para remover, com 5 segundos para desfazer.
- **Explorar:** fontes instaladas (filtradas pelos idiomas escolhidos); em cada fonte, Populares, Lançamentos,
  **Categorias** (os gêneros vêm dos filtros da própria extensão) e busca. O ícone no topo abre as **Extensões**.
- **Extensões:** instalar, atualizar e remover; idiomas e repositórios.
- **Título:** detalhes, adicionar à biblioteca, continuar, lista de capítulos (segure para selecionar vários: marcar
  lido/não lido, baixar, apagar download) e menu para baixar os próximos 5 ou todos os não lidos.
  - **Capa:** toque nela para ver em tela cheia (pinça ou toque duplo para zoom; toque ou "voltar" fecha).
  - **Busca de capítulo:** digite o número no campo acima da lista. O número exato vem primeiro, depois os que começam
    com ele ("10" acha 10, 100–109, 1000…) e os que têm o texto no nome. Aceita decimais (ex.: 134.5).
  - **Caçar a melhor fonte** (menu ⋮): veja abaixo.
- **Downloads:** fila com progresso. Os capítulos baixados abrem sem internet.

## Filtro +18 por título

Com o modo +18 desligado, as extensões só de conteúdo adulto ficam escondidas. Algumas fontes comuns misturam alguns
títulos adultos (o repositório as marca como "MIXED", por exemplo Nexus Mangás e Nexus Toons). Nelas, cada título do
Início e do Explorar é conferido pelos gêneros antes de aparecer (Hentai, Adulto, +18, Smut, Erótico… "Ecchi" e
"Mature" não contam). O resultado fica salvo no aparelho, então cada título só é conferido uma vez; na primeira vez a
lista dessas fontes pode demorar alguns segundos a mais. Na pesquisa valem os títulos já conferidos e o nome. Com o
modo +18 ligado, nada é filtrado.

## Buscar em todas as extensões

Na aba **Pesquisar**, o ícone de globo com lupa (ou o botão que aparece quando nenhuma fonte instalada acha o título)
abre **Buscar em todas as extensões**. Digite o nome e escolha quantas extensões testar (30, 60 ou todas). O app
pesquisa nas fontes instaladas e testa as extensões **não instaladas** nos seus idiomas: instala, pesquisa, mede e
**desinstala**. O resultado mostra as fontes que têm o título da **melhor para a pior** (mesma nota de 0 a 100, leitura
funcionando primeiro). Toque em **Instalar** na que preferir e depois em **Abrir**. Funciona mesmo sem nenhuma extensão
instalada, e não roda ao mesmo tempo que o caçador de fontes.

## Caçar a melhor fonte

Na página do título, menu ⋮ → **Caçar a melhor fonte**. O app:

1. pesquisa o título nas fontes instaladas;
2. testa até 30 extensões **ainda não instaladas** do repositório, nos idiomas escolhidos em Extensões (pt-BR primeiro,
   depois as multilíngues; sem +18 com o modo +18 desligado). Cada uma é instalada só para o teste;
3. dá uma **nota de 0 a 100** a cada fonte que tem a obra: cobertura (40), atualização (20), teste real de leitura (15),
   idioma (15) e velocidade (10). O teste de leitura baixa de fato a 1ª página do último capítulo; se falhar, a nota
   fica no máximo 20 e o motivo aparece (Cloudflare, tempo esgotado, 404…).

As extensões sem a obra ou com nota baixa são removidas; as boas ficam instaladas para você escolher. **Usar esta
fonte** troca a fonte do título: o novo entra na biblioteca no lugar do antigo, com os capítulos lidos copiados pelo
número (os downloads da fonte antiga continuam no aparelho). As reprovadas que nenhum título da biblioteca usa têm
**Desinstalar**. Dá para cancelar a qualquer momento; se o app for fechado no meio, as extensões temporárias são
removidas na próxima abertura. Extensões que você já tinha nunca são removidas pela caçada.

## Guia do app

Na primeira vez que o app é aberto no aparelho, o **Nori**, mascote do app, apresenta um guia de 8 telas, com desenhos do app que destacam onde
tocar: instalar as fontes, Início, Pesquisar, página do título, leitor, Biblioteca/Histórico e a escolha da cor do
tema. Ele aparece sozinho uma vez só (mesmo que a pessoa saia no meio) e não aparece para quem atualizou de uma
versão anterior. Para ver de novo: toque no Nori no topo do Início, ou em **⚙ Ajustes → Guia do app**.

<p>
  <img src="docs/screenshots/guia-extensoes.jpg" width="220" alt="Guia: instalar as fontes">
  <img src="docs/screenshots/guia-titulo.jpg" width="220" alt="Guia: página do título">
  <img src="docs/screenshots/busca-capitulo.jpg" width="220" alt="Busca de capítulo pelo número">
</p>

## Aparência

Em **⚙ Ajustes → Aparência**:

- **Cor do tema:** coral (padrão desde a 2.8.0), roxo, azul, ciano, verde, âmbar, laranja, vermelho ou rosa. Muda botões, abas, barras de
  progresso e destaques do app inteiro na hora.
- **Fundo:** escuro (padrão), preto (AMOLED) ou azul-noite.

A escolha fica salva no aparelho. A cor também pode ser escolhida na última tela do guia.

<img src="docs/screenshots/aparencia.jpg" width="220" alt="Ajustes → Aparência">

## Leitor

- Modos **rolagem contínua** (webtoon), **esquerda → direita**, **direita → esquerda** e **páginas na vertical**,
  trocados pelo botão de modo na barra de cima. O modo fica salvo por título; nos ajustes dá para fixar o modo dos
  títulos novos. No automático, o modo vem dos gêneros, e tiras longas (manhwa) passam sozinhas para a rolagem contínua.
- Tiras muito altas são desenhadas em fatias (passavam do limite de imagem da GPU e apareciam cortadas ou distorcidas).
- MangaDex: capítulos oficiais (ex.: One Piece em português, do MANGA Plus) não têm páginas na MangaDex e davam erro
  403. Eles aparecem marcados como "Só no MANGA Plus", com atalho para procurar o título em outras fontes; o app não
  manda para o site oficial, a leitura é sempre no próprio MangaVerse.
- **Fontes que bloqueiam apps** (ex.: Mugiwaras Oficial, Leitor de Mangas): o capítulo abre dentro do leitor, na página do
  próprio site, com os anúncios e a verificação dele. As barras, a troca de capítulo, o histórico e a marca de lido são do
  app; baixar e os modos de leitura não funcionam nelas. O app sempre tenta primeiro o leitor normal, então a
  espera pode chegar a 20 segundos. Se o site avisar "Bloqueador detectado", o app abre o capítulo de novo sozinho (até duas vezes); a seta circular faz o mesmo.
- **Zoom** com pinça ou toque duplo; com zoom, um dedo arrasta a página.
- **Lista de capítulos** no próprio leitor (ícone de lista na barra de baixo) para pular para qualquer capítulo.
- **Toques** nas bordas viram a página; as **teclas de volume** também.
- **Efeito ao virar a página**, nos ajustes do leitor: **Dobrar** como papel (padrão), **Deslizar** ou **Sem efeito**. Vale
  para os modos esquerda → direita e direita → esquerda.
- **Quadro a quadro**, nos ajustes do leitor: avançar passa por cada quadro antes de virar a página. Se os quadros não forem
  reconhecidos, a página aparece inteira.
- **Próximo capítulo:** no fim, continue arrastando até completar o anel e solte.
- Arraste a barra de baixo para ver a **miniatura** de cada página.
- As opções ficam **sempre visíveis**. O olho na barra de cima esconde tudo para ler sem elas; para trazê-las de volta,
  toque no botão flutuante, no número da página ou no meio da tela. A escolha vale para os próximos capítulos.
- Ao sair, a página do título volta para o capítulo que você estava lendo.
- Pré-carrega as próximas páginas e o começo do próximo capítulo; cache de 512 MB de imagens.
- Progresso salvo no aparelho; o capítulo é marcado como lido ao chegar ao fim.
- Ajustes: fundo preto/cinza/branco, espaço entre páginas, tela ligada e número da página.

<img src="docs/screenshots/leitor-ajustes.jpg" width="220" alt="Ajustes do leitor">

## Notificações de capítulos novos

O app procura capítulos novos dos títulos da biblioteca a cada 3, 6, 12 ou 24 horas (**Ajustes → Notificações**), mesmo
fechado, e também ao ser aberto, se passou da hora. Cada capítulo novo fica marcado no banco até o aviso sair, então uma
procura interrompida pelo Android não perde nada. Se os avisos não chegam, confira em Ajustes: a permissão de
notificações, a **economia de bateria** (alguns celulares barram o trabalho em segundo plano) e o resultado da última
procura. **Procurar agora** testa na hora.

## Dados do app

Ao sair do app, a biblioteca, o histórico, os capítulos lidos, os ajustes e a lista de extensões vão para
`Documentos/MangaVerse/MangaVerse-backup-AAAA-MM-DD.mvbak`, que o Android não apaga junto com o app (Android 10+). Depois
de reinstalar, o app pergunta na primeira abertura se você quer **recuperar**: escolha esse arquivo e ele junta os dados,
reabre e baixa as extensões de novo. O Android não deixa o app reinstalado ler o arquivo sem essa escolha.

A cópia é automática: não há o que exportar nem configurar. O arquivo é um JSON compactado (gzip). Capítulos baixados,
senhas e tokens de fontes ficam de fora. O backup do Google, se estiver ligado no celular, também leva o banco e os ajustes.

**Ajustes → Dados → Apagar todos os dados** deixa o app como recém-instalado e apaga também a cópia da pasta. Uma cópia de
uma instalação anterior que não foi recuperada continua lá: o Android só deixa apagá-la pelo gerenciador de arquivos.

## Limitações

- Downloads só andam com o app aberto (não há serviço em segundo plano).
- Ajustes próprios das extensões (`ConfigurableSource`, ex.: qualidade de imagem da MangaDex) ainda não têm tela;
  valem os padrões de cada extensão.
- Dos filtros das fontes, só o de gênero/categoria tem tela; os outros (status, ordem…) ainda não aparecem.
- Sem sincronização com o servidor MangaVerse: biblioteca e progresso ficam só no celular.
