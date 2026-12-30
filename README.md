# MangaVerse

Gerenciador self-hosted de **mangás, manhwas, manhuas e HQs**, no estilo do Sonarr: pesquisa em várias
fontes ao mesmo tempo, biblioteca pessoal, downloads em CBZ, leitor no navegador e monitoramento
automático de novos capítulos.

- **Backend:** Java 21, Spring Boot 4.1 (Web MVC, Data JPA, Security, Validation, Cache, Scheduling), WebClient, Flyway, PostgreSQL
- **Frontend:** React 19 + TypeScript, Vite, Tailwind CSS 4, React Router, TanStack Query, Axios, Lucide
- **Infra:** Docker Compose com PostgreSQL, backend, frontend (nginx), Suwayomi Server e Byparr

![Início do MangaVerse, com a leitura para continuar e os títulos recentes](docs/screenshots/dashboard.jpg)

## Telas

| Pesquisa global | Explorar |
|---|---|
| ![Pesquisa global com resultados agregados de várias fontes](docs/screenshots/pesquisa.jpg) | ![Explorar títulos populares](docs/screenshots/explorar.jpg) |
| **Minha Biblioteca** | **Detalhes do título** |
| ![Biblioteca com filtros e progresso](docs/screenshots/biblioteca.jpg) | ![Página do título com status, monitoramento e fontes](docs/screenshots/titulo.jpg) |
| **Capítulos com busca, ordem e uma versão por capítulo** | **Leitor** |
| ![Lista de capítulos com busca e ordenação](docs/screenshots/capitulos.jpg) | ![Leitor de página única](docs/screenshots/leitor.jpg) |
| **Biblioteca em lista** | **A página dobra como papel** |
| ![Biblioteca em lista, com o botão Continuar](docs/screenshots/biblioteca-lista.jpg) | ![Página do leitor sendo virada](docs/screenshots/leitor-dobra.jpg) |
| **Fontes e extensões (Suwayomi/Keiyoushi)** | **Configurações** |
| ![Gerenciamento de fontes e extensões](docs/screenshots/fontes.jpg) | ![Configurações de armazenamento, downloads e monitoramento](docs/screenshots/configuracoes.jpg) |

<p align="center"><img src="docs/screenshots/mobile.jpg" alt="Biblioteca e leitor no celular" width="520"></p>

### App Android

Funciona sem o servidor. Veja [mobile/README.md](mobile/README.md).

| Início | Biblioteca | Título | Leitor |
|---|---|---|---|
| ![Início do app Android](mobile/docs/screenshots/inicio.jpg) | ![Biblioteca do app Android](mobile/docs/screenshots/biblioteca.jpg) | ![Página do título no app Android](mobile/docs/screenshots/titulo.jpg) | ![Página dobrando no leitor do app Android](mobile/docs/screenshots/leitor-dobra.jpg) |

---

## Sumário

1. [Status do projeto](#status-do-projeto)
2. [Arquitetura](#arquitetura)
3. [Instalação com Docker (recomendado)](#instalação-com-docker-recomendado)
4. [Instalação no Arch Linux (sem Docker)](#instalação-no-arch-linux-sem-docker)
5. [Instalação no Windows](#instalação-no-windows) · [App para Windows, sem servidor](#app-para-windows-sem-servidor)
6. [Configuração](#configuração)
7. [Primeiros passos](#primeiros-passos)
8. [Integrações e limites das fontes](#integrações-e-limites-das-fontes)
9. [Armazenamento e formatos](#armazenamento-e-formatos)
10. [Segurança](#segurança)
11. [Testes](#testes)
12. [API REST](#api-rest)
13. [Limitações conhecidas e próximos passos](#limitações-conhecidas-e-próximos-passos)

---

## Status do projeto

Todas as fases planejadas foram implementadas e verificadas contra serviços reais
(MangaDex e Suwayomi v2.4.2366) e com a suíte automatizada (66 testes).

| Fase | Situação | O que foi entregue |
|---|---|---|
| 1 — Estrutura | ✅ Concluída | Backend Spring Boot, frontend React, PostgreSQL, Docker Compose, Flyway (`V1__initial_schema.sql`) |
| 2 — Integrações | ✅ Concluída | Cliente GraphQL do Suwayomi (schema conferido por introspecção), MangaDex, Comic Vine, gerenciamento de fontes/extensões/repositórios (Keiyoushi) |
| 3 — Pesquisa | ✅ Concluída | Pesquisa global paralela, agregação, deduplicação, prioridade pt-BR, filtros por tipo, página de detalhes |
| 4 — Biblioteca | ✅ Concluída | Adicionar/remover, status de leitura, favoritos, categorias, importação de arquivos locais |
| 5 — Downloads | ✅ Concluída | Fila persistente, concorrência configurável, pausa/retomada, cancelamento, retry, verificação de integridade, CBZ com `ComicInfo.xml` |
| 6 — Leitor | ✅ Concluída | Rolagem contínua, esq./dir., dir./esq. e páginas na vertical (como no app), página dupla, zoom, lista de capítulos, tela cheia, teclado, toque, progresso automático |
| 7 — Automação | ✅ Concluída | Monitoramento agendado, notificações, download automático opcional |
| 8 — Refinamento | ✅ Concluída | Interface responsiva, estados de carregamento/erro, testes, documentação |

**Verificado manualmente:** login com CSRF, pesquisa agregada (MangaDex + fonte do Suwayomi),
detalhes, adicionar à biblioteca, leitura remota e local, download para CBZ (no host via Docker),
importação local (CBZ, pasta de imagens, CBR via bsdtar), monitoramento agendado e telas no desktop e no celular.

**Não verificado ao vivo:** Comic Vine — não havia chave de API disponível. A integração segue
o formato documentado da API (confirmado com uma chamada real que retornou `Invalid API Key`) e está
coberta por testes com respostas simuladas. Veja [Limitações](#limitações-conhecidas-e-próximos-passos).

---

## Arquitetura

```
                ┌──────────────────────┐
 Navegador ───► │ frontend (nginx)     │  /api/* ─────────┐
                │ React + Vite build   │                  │
                └──────────────────────┘                  ▼
                                              ┌────────────────────────┐
                                              │ backend (Spring Boot)  │
                                              │  ContentProvider SPI   │
                                              │  ├─ MangaDexProvider ──┼──► api.mangadex.org
                                              │  ├─ ComicVineProvider ─┼──► comicvine.gamespot.com
                                              │  └─ SuwayomiSource… ───┼──► suwayomi:4567/api/graphql
                                              │  Downloads · Leitor ·  │        └─ extensões Keiyoushi
                                              │  Monitor · Biblioteca  │
                                              └───────┬───────┬────────┘
                                                      │       │
                                            PostgreSQL ◄┘       └► Biblioteca no host (CBZ/CBR/PDF)
```

### Camada de provedores

`com.mangaverse.provider.spi.ContentProvider`:

```java
List<RemoteTitle>   search(SearchQuery)
RemoteTitleDetails  getDetails(String externalId)
List<RemoteChapter> getChapters(String externalId, Set<String> languages)
Set<String>         getAvailableLanguages(String externalId)
List<RemoteChapter> checkUpdates(String externalId, Set<String> known, Set<String> languages)
List<PageRef>       getPages(String chapterId)        // somente se capabilities().read()
FetchedImage        fetchPage(PageRef)                 // somente se capabilities().read()
List<RemoteTitle>   discover(DiscoverKind, …)          // somente se capabilities().discover()
ProviderCapabilities capabilities()                    // o que o provedor realmente oferece
```

| Provedor | Pesquisa | Capítulos | Leitura | Download | Observação |
|---|---|---|---|---|---|
| MangaDex | ✅ | ✅ (filtra `pt-br`, `en`…) | ✅ (MangaDex@Home) | ✅ | Capítulos com `externalUrl` (editoras oficiais) só têm link |
| Fonte do Suwayomi (`suwayomi:<id>`) | ✅ | ✅ | ✅ | ✅ | A extensão roda no Suwayomi, nunca no backend |
| Comic Vine | ✅ (somente HQs) | ✅ edições (metadados) | ❌ | ❌ | Metadados: editora, sinopse, personagens, capa |
| Arquivos locais | — | ✅ | ✅ | — | CBZ, CBR, PDF, pastas de imagens |

### Banco de dados

Tabelas (todas com chave primária UUID): `users`, `providers`, `contents`, `content_sources`,
`chapters`, `downloads`, `reading_progress`, `library_entries`, `categories`, `app_settings`,
`update_history`. Restrições que evitam duplicidade:

- `content_sources (provider_id, external_id)` único — o mesmo título de uma fonte nunca é importado duas vezes;
- `chapters (content_source_id, external_id)` e `chapters (local_path)` únicos;
- `library_entries (user_id, content_id)` e `reading_progress (user_id, chapter_id)` únicos;
- índice parcial `downloads (chapter_id) WHERE status IN ('QUEUED','DOWNLOADING','PAUSED')` — um download ativo por capítulo.

### Estrutura do repositório

```
mangaverse/
├── backend/                 Spring Boot (Maven wrapper incluso)
│   ├── src/main/java/com/mangaverse/
│   │   ├── provider/        SPI, MangaDex, Comic Vine, Suwayomi, proxy de imagens
│   │   ├── search/          pesquisa global e agregação
│   │   ├── content/         títulos, fontes, capítulos
│   │   ├── library/         biblioteca, categorias, importação local
│   │   ├── download/        fila, motor de downloads, CBZ
│   │   ├── reader/          páginas e progresso
│   │   ├── monitor/         monitoramento e notificações
│   │   ├── storage/         PathGuard, nomes de arquivo, leitores CBZ/CBR/PDF
│   │   └── …                config, user, settings, dashboard, common
│   └── src/main/resources/db/migration/   migrations Flyway
├── frontend/                React + Vite
├── mobile/                  app Android (Kotlin + Compose), sem servidor
├── desktop/                 app para Windows, com as mesmas telas e fontes do app Android
├── docs/suwayomi-schema.md  operações GraphQL validadas
├── docker-compose.yml
└── .env.example
```

---

## Instalação com Docker (recomendado)

Requisitos: Docker 24+ com Docker Compose v2.

```bash
cd mangaverse
cp .env.example .env
# edite .env: troque POSTGRES_PASSWORD, defina MANGAVERSE_ADMIN_PASSWORD e as pastas da biblioteca
mkdir -p data/library data/extra          # ou as pastas que você indicar no .env
docker compose up -d --build
```

Acesse **http://localhost:5180** e entre com `MANGAVERSE_ADMIN_USERNAME` / `MANGAVERSE_ADMIN_PASSWORD`.
Se a senha ficar vazia, uma senha aleatória é gerada na primeira inicialização:

```bash
docker compose logs backend | grep "Senha gerada"
```

Serviços e portas (todas publicadas apenas em `127.0.0.1` por padrão):

| Serviço | Porta | Volume persistente |
|---|---|---|
| frontend (nginx) | `5180` | — |
| backend | `8090` | `backend_data` (cache de CBR, temporários de download) |
| postgres | `5433` | `postgres_data` |
| suwayomi | `4567` | `suwayomi_data` (extensões, repositórios, cache) |

Para acessar de outros dispositivos da rede, defina `FRONTEND_BIND=0.0.0.0` no `.env`.

### Volumes da biblioteca no Linux

A biblioteca fica **no host**, fora dos containers. No `.env`:

```env
MANGAVERSE_LIBRARY_HOST_DIR=/mnt/HD2/MangaVerse   # montado como /library no container
MANGAVERSE_EXTRA_HOST_DIR=/mnt/HD3/HQs            # montado como /extra (opcional)
PUID=1000                                          # saída de `id -u`
PGID=1000                                          # saída de `id -g`
```

Crie as pastas antes de subir (`mkdir -p /mnt/HD2/MangaVerse`) para que pertençam ao seu usuário.
Na interface, em **Configurações → Armazenamento**, escolha subpastas de `/library` ou `/extra`
(ex.: `/library/Mangas` e `/extra/HQs`). Para montar mais discos, adicione linhas em
`services.backend.volumes` e inclua o destino em `MANGAVERSE_STORAGE_ALLOWED_ROOTS`
(no `docker-compose.yml`), por exemplo `/library,/extra,/disco3`.

### Volumes da biblioteca no Windows (Docker Desktop)

Use caminhos com barra normal no `.env`:

```env
MANGAVERSE_LIBRARY_HOST_DIR=D:/MangaVerse
MANGAVERSE_EXTRA_HOST_DIR=E:/HQs
```

No Docker Desktop, confirme em *Settings → Resources → File sharing* que as unidades estão
compartilhadas (no backend WSL 2 isso é automático). `PUID`/`PGID` podem ficar com o padrão.
Para melhor desempenho com bibliotecas grandes, prefira pastas dentro do WSL
(`\\wsl$\Ubuntu\home\usuario\MangaVerse`).

### Comandos úteis

```bash
docker compose logs -f backend      # logs estruturados (JSON/ECS)
docker compose pull suwayomi        # atualizar o Suwayomi
docker compose up -d --build        # aplicar atualizações do MangaVerse
docker compose down                 # parar (dados permanecem nos volumes)
```

---

## Instalação no Arch Linux (sem Docker)

```bash
sudo pacman -S --needed jdk21-openjdk nodejs npm postgresql libarchive
# libarchive fornece o bsdtar (leitura de CBR). Alternativa: `unrar` ou `7zip`.

# PostgreSQL
sudo -iu postgres initdb -D /var/lib/postgres/data
sudo systemctl enable --now postgresql
sudo -iu postgres psql -c "CREATE USER mangaverse WITH PASSWORD 'troque-esta-senha';"
sudo -iu postgres psql -c "CREATE DATABASE mangaverse OWNER mangaverse;"
```

Suwayomi: use o JAR das releases oficiais (`java -jar Suwayomi-Server-vX.Y.Z.jar`),
um pacote do AUR (pesquise `suwayomi` no seu AUR helper) ou apenas o container
(`docker compose up -d suwayomi`, o caminho mais simples). Ele precisa responder em `http://localhost:4567`.

Backend (porta 8090):

```bash
cd backend
export DB_URL=jdbc:postgresql://localhost:5432/mangaverse
export DB_USERNAME=mangaverse DB_PASSWORD=troque-esta-senha
export MANGAVERSE_ADMIN_PASSWORD=uma-senha-forte
export MANGAVERSE_STORAGE_ALLOWED_ROOTS=/mnt/HD2,/home/$USER/Documentos/MangaVerse
export MANGAVERSE_LIBRARY_DIR=/mnt/HD2/MangaVerse
export COMICVINE_API_KEY=            # opcional
./mvnw spring-boot:run               # ou: ./mvnw package && java -jar target/mangaverse-backend-0.1.0.jar
```

Frontend em modo desenvolvimento (porta 5180, faz proxy de `/api` para `localhost:8090`):

```bash
cd frontend
npm install
npm run dev
```

Para produção sem Docker, gere `npm run build` e sirva `frontend/dist` com qualquer servidor web que
encaminhe `/api` para o backend (o arquivo `frontend/nginx.conf` serve de modelo).

---

## Instalação no Windows

1. Instale o **JDK 21** (Eclipse Temurin), **Node.js 22 LTS**, **PostgreSQL 16** e o **7-Zip**
   (adicione `C:\Program Files\7-Zip` ao `PATH` para leitura de CBR).
2. Crie o usuário e o banco `mangaverse` pelo pgAdmin ou `psql`.
3. Rode o Suwayomi (pacote para Windows das releases oficiais em github.com/Suwayomi/Suwayomi-Server,
   ou `docker compose up -d suwayomi` com o Docker Desktop).
4. Backend (PowerShell):

   ```powershell
   cd backend
   $env:DB_URL="jdbc:postgresql://localhost:5432/mangaverse"
   $env:DB_USERNAME="mangaverse"; $env:DB_PASSWORD="troque-esta-senha"
   $env:MANGAVERSE_ADMIN_PASSWORD="uma-senha-forte"
   $env:MANGAVERSE_STORAGE_ALLOWED_ROOTS="D:\MangaVerse,E:\HQs"
   $env:MANGAVERSE_LIBRARY_DIR="D:\MangaVerse"
   .\mvnw.cmd spring-boot:run
   ```

5. Frontend: `cd frontend; npm install; npm run dev` e acesse http://localhost:5180.

Nomes de arquivo são higienizados para serem válidos no Windows (caracteres `<>:"/\|?*` e nomes
reservados como `CON` são tratados).

---

## App para Windows, sem servidor

`desktop/` é o MangaVerse como programa do Windows 10/11 de 64 bits: um `.exe` só, que não precisa de Docker,
banco de dados nem do backend acima. Tem as telas do app Android e usa as mesmas extensões Keiyoushi.

1. Baixe o `MangaVerse-<versão>.exe` da release `desktop-v…` em
   [Releases](https://github.com/lucas-mcarvalho/mangaverse/releases) e abra.
2. O arquivo não tem assinatura digital: se o Windows avisar, clique em **Mais informações → Executar assim mesmo**.
3. Instale uma extensão e comece a ler. Para trazer a biblioteca do celular, escolha o arquivo
   `MangaVerse-backup` da pasta Documentos/MangaVerse dele na primeira abertura.

- **Leitor:** setas, Page Up/Down, roda do mouse e `Ctrl` + roda para o zoom; `F11` para tela cheia, `Esc` para sair dela,
  `Q` para o quadro a quadro. O efeito ao virar a página (dobrar, deslizar ou sem efeito) fica nos ajustes do leitor.
- **Sites com verificação ou login:** o app abre uma janela do Edge; você faz a verificação, fecha a janela e ele usa os cookies dela.
  Extensões que precisam de um navegador embutido (MangaFire, Blitz Toons, Funktoon) não funcionam no PC.
- **Dados:** `%LOCALAPPDATA%\MangaVerse` (biblioteca, extensões, capítulos baixados e o programa em `programa`).
  Para remover tudo, feche o app e apague essa pasta e o `.exe`.

Para compilar: `cd desktop && ./build.sh` (Linux ou WSL com Docker); o resultado fica em `desktop/dist/`.

---

## Configuração

Todas as credenciais vêm de variáveis de ambiente (nunca do código). Principais variáveis:

| Variável | Padrão | Descrição |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5433/mangaverse` | Conexão com o PostgreSQL |
| `MANGAVERSE_ADMIN_USERNAME` / `_PASSWORD` | `admin` / *(gerada)* | Administrador criado na primeira execução |
| `MANGAVERSE_STORAGE_ALLOWED_ROOTS` | `~/MangaVerse` | **Únicos** diretórios que o sistema pode ler/gravar (separados por vírgula) |
| `MANGAVERSE_LIBRARY_DIR` | `~/MangaVerse/Biblioteca` | Biblioteca padrão (`Mangas/` e `HQs/` dentro dela) |
| `MANGAVERSE_DATA_DIR` | `~/.local/share/mangaverse` | Cache de CBR e temporários de download |
| `MANGAVERSE_CBR_EXTRACTOR` | `auto` | `bsdtar`, `unrar`, `7z` ou `auto` |
| `MANGAVERSE_USER_AGENT` | `MangaVerse/0.1 (...)` | User-Agent enviado às APIs (o MangaDex exige identificação) |
| `COMICVINE_API_KEY` | *(vazio)* | Chave do Comic Vine; sem ela o provedor fica "Não configurado" |
| `SUWAYOMI_URL` | `http://localhost:4567` | Endereço do Suwayomi |
| `SUWAYOMI_USERNAME` / `_PASSWORD` | *(vazio)* | Se o Suwayomi usar autenticação básica |
| `SUWAYOMI_MAX_SOURCES_PER_SEARCH` | `16` | Máximo de fontes do Suwayomi consultadas por pesquisa (as excedentes aparecem como "não consultada") |
| `MANGAVERSE_SOURCE_HUNT_MAX_CANDIDATES` | `30` | Extensões não instaladas testadas por caçada ("Caçar a melhor fonte") e o padrão da busca em todas as extensões |
| `MANGAVERSE_SOURCE_HUNT_TIMEOUT` | `45s` | Tempo máximo por fonte na caçada (instalar, pesquisar e testar a leitura) |
| `MANGAVERSE_SOURCE_HUNT_CONCURRENCY` | `1` | Fontes testadas ao mesmo tempo (1 ou 2) |
| `MANGAVERSE_SOURCE_HUNT_MIN_SCORE` | `40` | Nota mínima (0–100) para uma extensão testada continuar instalada |
| `MANGADEX_ENABLED`, `COMICVINE_ENABLED`, `SUWAYOMI_ENABLED` | `true` | Liga/desliga integrações |
| `LOG_FORMAT` | *(texto)* | `ecs`, `logstash` ou `gelf` para logs estruturados |

Configurações ajustáveis pela interface (persistidas em `app_settings`): pastas de mangás e HQs,
downloads simultâneos (1–6), downloads automáticos, intervalo do monitoramento (mín. 30 min),
idiomas preferidos (padrão `pt-br, en`) e classificação de conteúdo do MangaDex.

---

## Primeiros passos

1. **Fontes e extensões** → *Adicionar Keiyoushi* (repositório de extensões compatível com o Suwayomi).
2. Filtre por **Português (BR)** e instale as extensões desejadas. As fontes são sincronizadas
   automaticamente; fontes pt-BR já vêm habilitadas na pesquisa (as demais podem ser ligadas manualmente).
   Em cada fonte dá para definir o **tipo** (Automático, Mangá, Manhwa, Manhua ou HQ). Extensões de HQ conhecidas,
   como o HQ Now!, já entram como HQ: os títulos aparecem no filtro "HQ", usam "Edição" e são baixados em `HQs/`.
3. **Pesquisa global**: digite, por exemplo, *Solo Leveling* ou *Batman Absolute*. Cada resultado mostra
   de quais fontes veio; resultados com tradução pt-BR aparecem primeiro. Em **Fontes: todas** escolha em quais
   fontes pesquisar (atalhos *Todas*, *Sem +18*, *Só +18* e *Só PT-BR*; a escolha fica salva no navegador). Com o
   modo +18 ligado, o filtro **Tudo / Sem +18 / Só +18** fica ao lado da busca e as fontes e resultados adultos ganham
   o selo 18+. Também há um atalho para pesquisar numa fonte só na lista de fontes instaladas. Abrir um resultado e
   voltar mostra os mesmos resultados, na mesma rolagem, sem consultar as fontes de novo (por 30 minutos); as
   pesquisas recentes aparecem com a busca vazia.
   A seleção é aplicada antes do limite de fontes do Suwayomi, permitindo consultar uma fonte que ficaria
   de fora da pesquisa global por prioridade. Para Read Comics Online e ComicHubFree, procure as extensões
   no idioma **Inglês**, instale/atualize e confira se a fonte está habilitada e com o tipo **HQ**.
4. **Explorar** é o catálogo: escolha uma fonte no topo (fica lembrada) e veja **Em alta** (carrossel), **Lançamentos
   recentes**, **Categorias**, **Populares** e novidades de outras fontes. "Ver tudo" e cada categoria abrem a lista
   completa, que carrega mais ao rolar. As categorias vêm do filtro de gêneros de cada extensão (tags de gênero na
   MangaDex); fontes sem esse filtro, como Manga Livre e Mugiwaras, não mostram categorias.
5. Abra um título → **Adicionar à biblioteca** (ou *Adicionar e monitorar*).
6. Na página do título: **Ler**, baixar capítulos individuais, por seleção, por volume ou *Baixar faltantes*.
7. Ative **Monitorar novas edições** e, se quiser, **Baixar automaticamente** (exige também a opção
   global em Configurações).
8. **Notificações**: favoritar um título já liga o monitoramento de capítulos novos (dá para desligar na página dele).
   Além do sino no topo, o navegador pode avisar de capítulos novos dos títulos monitorados e de
   versão nova do MangaVerse (quando o servidor é atualizado aparece também uma faixa com *Recarregar*). Ligue em
   **Configurações → Notificações do navegador**. Funciona com uma aba aberta, mesmo minimizada, e o navegador só
   permite notificações em HTTPS ou em `localhost`.
9. **Configurações → Aparência**: 8 cores de destaque e 3 tons de fundo (escuro, AMOLED, azul-noite), as mesmas do
   app Android. Na página do título, clique na capa para vê-la em tela cheia com zoom.
10. **Minha Biblioteca** aparece em grade ou em lista (botão ao lado do filtro; a escolha fica salva). Ao remover um título do
   histórico, dá para desfazer por 5 segundos. Com as animações reduzidas no sistema, nada se desloca na tela.
11. Já tem arquivos? **Minha Biblioteca → Importar arquivos locais** e escolha a pasta.
12. Na lista de capítulos, use a **busca** (número como `105` ou `cap 105`, ou parte do título/grupo) e alterne entre
   **mais antigos** e **mais recentes primeiro** — a ordem escolhida é lembrada.
13. Faltando capítulos? Na página do título, **Encontrar mais fontes** procura a mesma obra nas outras
   fontes habilitadas e vincula as que trazem capítulos legíveis que você ainda não tem. Por padrão a lista mostra
   **uma versão por capítulo** (baixada > legível no idioma preferido > legível em outro idioma > link oficial).

**Leitor** (igual ao do app Android):

- Modos **rolagem contínua** (webtoon), **esquerda → direita**, **direita → esquerda** e **páginas na vertical**, no
  botão de modo da barra de cima. O modo fica salvo por título; nos ajustes dá para fixar o modo dos títulos novos. No
  automático, o modo vem do tipo (manhwa na rolagem contínua, HQ da esquerda para a direita, mangá da direita para a
  esquerda) e tiras longas passam sozinhas para a rolagem contínua.
- **Efeito ao virar a página** (nos ajustes, para os modos esquerda → direita e direita → esquerda): **dobrar como papel**
  (padrão), **deslizar** ou **sem efeito**. Vire arrastando, tocando/clicando nas bordas ou pelo teclado.
- **Quadro a quadro** (nos ajustes ou na tecla `Q`): avançar passa por cada quadro antes de virar a página. Se os quadros
  não forem reconhecidos, a página aparece inteira.
- No fim do capítulo, continue arrastando até completar o anel e solte para abrir o **próximo capítulo**.
- **Zoom**: roda do mouse sobre a página (nos modos paginados) ou sobre a lupa da barra de cima, `Ctrl` + roda, pinça,
  toque/clique duplo ou `+`/`−`/`0`. Com zoom, arraste para mover a página.
- Barra de baixo com a página atual, controle de página (com a miniatura ao arrastar), capítulo anterior/próximo e a **lista de capítulos** (também
  na tecla `C`), que mostra o que já foi lido e onde você parou.
- Os controles ficam **sempre visíveis**; o botão de olho na barra de cima faz com que sumam sozinhos. Para
  trazê-los de volta: mexa o mouse, toque no botão flutuante (que os fixa de novo) ou no meio da tela.
- Ao sair, a página da obra volta para o capítulo que você estava lendo.
- Ajustes: fundo preto/cinza/branco, duas páginas lado a lado, página cabendo na tela ou ocupando a largura, largura
  da rolagem contínua, espaço entre páginas, toques nas bordas, tela ligada e número da página.
- Pré-carrega as próximas páginas e o começo do próximo capítulo; ao terminar, o capítulo é marcado como lido.

Atalhos: `←`/`→` navegam (respeitando a direção), `Espaço`/`PgDn` avançam, `F` tela cheia, `+`/`−`/`0` zoom,
`C` capítulos, `Q` quadro a quadro, `N`/`P` próximo/anterior capítulo, `Esc` volta.

### Comunidades de HQs em PT-BR

Em **Fontes e extensões → HQs em português · comunidades de fãs**, o cartão **HQ Now!**
permite instalar sua extensão pelo Keiyoushi, sincronizar e habilitar a fonte com o tipo **HQ**
e prioridade 15. Se já estiver habilitada como HQ, o botão abre a pesquisa filtrada por essa fonte.
A instalação exige o Suwayomi conectado; a leitura depende da disponibilidade do site.

O cartão **Só Quadrinhos** abre https://site.soquadrinhos.com/ em outra aba. É um acesso
externo: não há integração de pesquisa, leitura ou download desta comunidade no MangaVerse.
Arquivos obtidos separadamente podem ser adicionados em **Minha Biblioteca → Importar arquivos locais**.

### Preparar uma edição em português antes de ler

Na lista de edições de um título, clique em **Traduzir → Preparar tradução** ao lado de uma
edição em inglês. Arquivos locais com idioma desconhecido também oferecem essa opção, assumindo
texto em inglês. O leitor também possui um botão **Traduzir**. O processamento continua no servidor
quando a janela ou o navegador é fechado; o progresso mostra quantas páginas estão prontas.
Ao terminar, use **Ler em português** e alterne entre **Português / Original** no leitor.
Para refazer uma edição já traduzida (por exemplo, depois de uma atualização do tradutor), abra
**Traduzir** e use **Traduzir novamente → Confirmar**: as páginas traduzidas dessa edição são
apagadas e a preparação recomeça do zero; o arquivo original não é alterado.
Com a edição pronta, a mesma janela oferece **Salvar em pasta** (escolha uma pasta permitida do
servidor, como a biblioteca ou o disco extra; o CBZ `Título - Edição (PT-BR).cbz` nunca sobrescreve um
arquivo existente) e **Baixar** (o navegador baixa o CBZ; no celular, vai para os downloads do aparelho).

O serviço `translator` localiza o texto com o detector neural CRAFT (EasyOCR), agrupa as linhas por
balão, lê cada balão ampliado com Tesseract e traduz com Argos Translate, sem chave de API e sem enviar
imagens a serviços externos. Na primeira inicialização, ele baixa o detector e o modelo direto `en → pb`
(português brasileiro, código usado pelo Argos) e os mantém no volume `translation_models`. A tradução
é automática e pode errar nomes e contexto dos diálogos. O download inicial exige internet; com os
modelos instalados, o processamento é local em CPU (cerca de 6 a 8 s por página com 4 núcleos).
Em **Configurações → Tradução**, escolha quantos núcleos da CPU o tradutor usa: mais núcleos
aceleram a detecção do texto, mas deixam o computador mais ocupado durante a tradução. A mudança
vale a partir da próxima página, sem reiniciar o serviço.
Os modelos ocupam de 1 a 4 GB de RAM enquanto traduzem e ficam num processo separado, que é
encerrado após `TRANSLATOR_IDLE_MINUTES` (padrão: 5) sem páginas; parado, o serviço usa poucos MB
e nenhuma CPU. A próxima página recarrega os modelos automaticamente em alguns segundos.

```bash
docker compose up -d --build translator backend frontend
docker compose logs -f translator
```

Espere a mensagem **Tradutor local pronto** antes de preparar a primeira edição. O download do
modelo e o primeiro carregamento podem demorar. Se iniciar antes disso, a tarefa pode falhar com
"Tradutor local indisponível"; depois de o serviço ficar pronto, clique em **Retomar tradução**.
Para usar o backend fora do Compose, publique a porta do worker apenas em localhost e configure
`MANGAVERSE_TRANSLATION_URL=http://localhost:8091`.

Uma edição é processada por vez, com até duas páginas em paralelo para limitar memória e carga
na fonte. Páginas e progresso são salvos em `backend_data:/data/translations/` (ou no `data-dir`
configurado). Falhas e cancelamentos preservam as páginas concluídas; **Retomar tradução** processa
somente as restantes. Tarefas que estavam na fila ou em processamento são retomadas quando o
backend reinicia. O cancelamento impede novas páginas e a publicação da versão pronta; uma chamada
já em andamento pode levar algum tempo para encerrar. Limites: 2000 páginas por edição, 25 MB e
30 milhões de pixels por imagem. A versão em português só é liberada depois de toda a edição pronta.

A composição apaga o texto com a própria cor do balão ou da legenda, sem tocar no contorno, e
reescreve a tradução com fonte de quadrinhos (Comic Neue), com as linhas acompanhando o formato do
balão. Letras em caixa-alta são traduzidas em caixa normal (o tradutor erra muito com caixa-alta) e
devolvidas em caixa-alta; nomes próprios são mantidos com ajuda de um dicionário de inglês, que também
corrige trocas comuns do OCR. Texto desenhado direto sobre a arte (onomatopeias, logotipos, placas)
é mantido como está, pois não há fundo liso para repintar. Não reconstrói desenhos nem letras
artísticas. Textos não reconhecidos podem permanecer em inglês; OCR, nomes próprios e traduções
automáticas podem conter erros. Edições preparadas por uma versão anterior do tradutor são refeitas
ao preparar a tradução novamente. O arquivo original e o progresso de leitura são preservados. A velocidade depende do hardware,
da resolução e da disponibilidade das páginas na fonte; não há tempo fixo prometido.

### Remover títulos em leitura

**Remover do histórico**, em **Continuar lendo**, tira o título só dali: ele segue na biblioteca, com os capítulos lidos
marcados, e volta ao ser lido de novo.

Use **Remover** no cartão de **Minha Biblioteca** ou de **Continuar lendo**. A ação remove a entrada
da biblioteca e o título sai de **Continuar lendo**, preservando arquivos baixados e histórico.
Também há **Remover da biblioteca** na página do título. Abrir e ler o título novamente pode
adicioná-lo à biblioteca, conforme o comportamento normal de salvamento de progresso.

---

## Integrações e limites das fontes

### MangaDex (`api.mangadex.org`)

Endpoints usados (conferidos ao vivo): `GET /manga`, `GET /manga/{id}`, `GET /manga/{id}/feed`
(com `translatedLanguage[]`), `GET /at-home/server/{chapterId}`, `GET /ping` e capas em
`uploads.mangadex.org/covers/{id}/{arquivo}.512.jpg`.

- **Limite de requisições:** 4 req/s para a API e ~0,6 req/s para `/at-home/server` (limite oficial de 40/min).
- **MangaDex@Home:** cada imagem baixada de um nó `*.mangadex.network` é reportada em
  `api.mangadex.network/report`, como exige a documentação.
- **Atribuição:** o grupo de tradução (scanlator) é exibido em cada capítulo e gravado no `ComicInfo.xml`.
- Capítulos de editoras oficiais (`externalUrl`, em geral MANGA Plus) **não são baixados**; aparece apenas o link.
  O MangaDex não hospeda as páginas desses capítulos, e obtê-las do site oficial exigiria contornar a proteção
  das imagens. A página do título informa quantos capítulos estão nessa situação e oferece *Procurar em outras fontes*,
  que vincula extensões instaladas que tenham esses capítulos (só vincula fontes que acrescentam algo, para não
  duplicar a mesma origem, como o MangaDex direto e via Suwayomi).
- A classificação de conteúdo padrão é *safe* + *suggestive* (ajustável em Configurações).

### Suwayomi + Keiyoushi

#### ComicHubFree e Read Comics Online (en): Cloudflare

O Compose inclui **Byparr**, serviço auxiliar compatível com FlareSolverr usado pelo Suwayomi
quando uma fonte apresenta um desafio Cloudflare. Ele fica na rede interna do Docker, sem porta
publicada no host. A integração vem habilitada; para desligá-la, defina
`SUWAYOMI_FLARESOLVERR_ENABLED=false` no `.env`.

Para aplicar a configuração a uma instalação existente, na pasta do projeto:

```bash
docker compose up -d byparr suwayomi
docker compose up -d --build backend frontend
```

Em **Fontes e extensões**, filtre por **Inglês**, atualize ComicHubFree e Read Comics Online
se houver atualização, sincronize as fontes e habilite ambas com o tipo **HQ**.
Em **Pesquisa**, selecione uma fonte de cada vez e procure `Batman`.
O primeiro acesso pode levar mais de um minuto; o backend permite até 100 segundos para buscas
do Suwayomi, mantendo 25 segundos para os outros provedores.

Se a busca continuar bloqueada, consulte:

```bash
docker compose logs --tail=100 byparr suwayomi
```

Uma mensagem de integração desativada indica que o contêiner do Suwayomi ainda não recebeu
`FLARESOLVERR_ENABLED=true`. Erros de conexão com `byparr:8191` indicam que o serviço auxiliar
não está pronto ou não está acessível. Desafios podem continuar falhando mesmo com a configuração
correta; a inclusão do serviço não garante acesso a cada site.

Referências: [Compose oficial do Suwayomi](https://github.com/Suwayomi/Suwayomi-Server-docker/blob/main/docker-compose.yml)
e [variáveis do contêiner](https://github.com/Suwayomi/Suwayomi-Server-docker#environment-variables).

#### Filtro +18 por título

Com o modo +18 desligado, as extensões só de conteúdo adulto ficam escondidas. Algumas fontes comuns misturam alguns
títulos adultos no catálogo (o repositório as marca como **MIXED**, por exemplo Nexus Mangás e Nexus Toons). Nelas,
cada título do **Explorar** (populares, lançamentos, categorias e "Ver tudo") é conferido pelos gêneros antes de
aparecer: Hentai, Adulto, +18, Smut, Erótico, Pornográfico e parecidos escondem o título ("Ecchi" e "Mature" não
contam). O resultado fica salvo no banco, então cada título só é conferido uma vez; na primeira visita a uma fonte
dessas o catálogo pode demorar alguns segundos a mais. Na **pesquisa** valem os títulos já conferidos e o nome (conferir
todos deixaria a pesquisa lenta). Abrir um título também registra o resultado. Com o modo +18 ligado, nada é filtrado.

#### Caçador de fontes e nota de qualidade

Na página do título, **Caçar a melhor fonte** procura a obra em todas as fontes e monta um ranking de qualidade:

1. Pesquisa o título nas fontes já instaladas.
2. Testa extensões **ainda não instaladas** do repositório: primeiro as dos seus idiomas (pt-BR antes), depois as
   multilíngues. Pula as obsoletas e, com o modo +18 desligado, as adultas. Para HQs, as extensões de HQ vêm primeiro;
   para mangás e manhwas elas ficam de fora. Cada uma é instalada temporariamente, pesquisada pelo título principal e
   pelos alternativos, e a obra é confirmada pelo nome (mesma regra de "Encontrar mais fontes").
3. Avalia cada fonte que tem a obra e dá uma **nota de 0 a 100**:

| Componente | Pontos | Como é medido |
|---|---|---|
| Cobertura | 40 | Último capítulo vs. o maior conhecido entre todas as fontes (25) e nº de capítulos legíveis vs. a fonte mais completa (15) |
| Atualização | 20 | Dias desde o capítulo mais recente (obra concluída que tem o último capítulo não perde pontos) |
| Teste de leitura | 15 | Busca as páginas do último capítulo e **baixa de fato a 1ª imagem** pelo mesmo caminho do leitor: precisa responder 200, ser imagem e ter mais de 5 KB |
| Idioma | 15 | 15 para o 1º idioma das Configurações, 8 para o 2º, 4 para os demais |
| Velocidade | 10 | Tempo médio de resposta |

Se o teste de leitura falhar, a nota fica **no máximo 20** e o motivo aparece no ranking (Cloudflare, tempo esgotado,
404, imagem vazia…). Avaliações com menos de 24 h são reaproveitadas.

Extensões testadas com nota baixa ou sem a obra são desinstaladas. As boas **continuam instaladas, mas nada é
vinculado sozinho**: no ranking, **Usar esta fonte** vincula a escolhida, e as reprovadas que nenhum título usa têm
**Desinstalar**. Extensões que já estavam instaladas antes da caçada nunca são removidas.

A caçada roda em segundo plano, uma por vez, com 1–2 fontes em paralelo e tempo limite por fonte (veja as variáveis
`MANGAVERSE_SOURCE_HUNT_*`). Dá para cancelar a qualquer momento: as extensões temporárias são desinstaladas. Se o
backend reiniciar no meio, a caçada é marcada como cancelada e a limpeza acontece na inicialização.

**Encontrar mais fontes** também passou a usar o teste de leitura: só vincula fontes cuja leitura funcionou.

#### Buscar em todas as extensões

Para um título que você ainda **não tem na biblioteca** (ou quando nenhuma fonte instalada o encontra), use
**Buscar em extensões** no menu lateral, ou o atalho na Pesquisa global. Digite o nome e escolha quantas extensões
testar (30, 60 ou todas). O MangaVerse:

1. pesquisa o nome nas fontes já instaladas;
2. testa as extensões **não instaladas** do repositório, nos seus idiomas (pt-BR primeiro; sem +18 com o modo
   desligado): instala, pesquisa, mede e **desinstala**;
3. mostra as fontes que têm o título da **melhor para a pior**, com a mesma nota de 0 a 100 (leitura funcionando
   primeiro). Resultados com o nome só parecido levam o selo "Nome parecido".

Nada fica instalado sozinho: toque em **Instalar extensão** na melhor e depois em **Abrir título**. Uma busca por vez
(na mesma fila do caçador de fontes); dá para cancelar a qualquer momento, e só a última busca fica guardada.

O app Android tem o mesmo caçador (menu ⋮ da página do título), com a mesma nota.

#### Integração

Detalhes em [`docs/suwayomi-schema.md`](docs/suwayomi-schema.md). O backend **não executa APKs**: ele só
conversa com o Suwayomi via GraphQL. Fontes offline, removidas ou com erro não interrompem a pesquisa —
o resultado mostra o status de cada fonte (OK, erro, tempo limite).

### Comic Vine

Usado **somente para metadados de HQs** (série, editora, número da edição, datas, sinopse, personagens,
capa). Requer chave própria (`COMICVINE_API_KEY`) e permite apenas uso **não comercial**. Endpoints:
`/search/?resources=volume`, `/volume/4050-{id}/`, `/issues/?filter=volume:{id}`. O cliente limita a
0,5 req/s (o Comic Vine permite 200 requisições por recurso por hora). Para uma HQ local, use
*Vincular fonte* na página do título para trazer metadados e acompanhar novas edições.

### Confiabilidade

- Timeouts de conexão (10 s) e resposta (30 s) em todas as chamadas externas;
- Retry com backoff exponencial para erros transitórios (5xx, 429, falhas de rede);
- Cache de metadados (Caffeine): pesquisa 10 min, detalhes 1 h, capítulos 15 min;
- Falhas de um provedor são registradas na página de Fontes e não derrubam os demais.

---

## Armazenamento e formatos

Organização dos downloads:

```
<Biblioteca>/
  Mangas/
    One Piece/
      Capitulo 001.cbz
      Capitulo 010.5.cbz
      Capitulo 011 [en].cbz        ← idioma diferente do preferido
  HQs/
    Batman Absolute/
      Edicao 001.cbz
```

- Se já existir um arquivo válido com o mesmo nome (biblioteca reaproveitada), ele é **verificado e
  adotado** em vez de baixado de novo; versões diferentes do mesmo capítulo recebem sufixo
  (`[grupo]`, `(2)`), nunca sobrescrevem outro capítulo.
- Durante o download as páginas ficam em `MANGAVERSE_DATA_DIR/tmp/downloads/<id>` — **pausar preserva**
  as páginas já baixadas e a retomada continua de onde parou (inclusive após reiniciar o backend).
- Ao final o CBZ é montado como `.part`, **verificado** (CRC de cada entrada + assinatura de imagem),
  movido atomicamente e registrado com **SHA-256**. *Downloads → Verificar integridade* reconfere tudo.
- Importação local **não move nem renomeia** arquivos.

| Formato | Leitura | Como |
|---|---|---|
| CBZ / ZIP | ✅ | Páginas lidas direto do ZIP, sem extração |
| Pasta de imagens (JPG, PNG, WebP, GIF, AVIF) | ✅ | Leitura direta |
| PDF | ✅ | Páginas renderizadas sob demanda (Apache PDFBox) |
| CBR / RAR | ✅ com ferramenta externa | `bsdtar` (pacote `libarchive`, incluso na imagem Docker), `unrar` ou `7z`; extração única em cache interno com verificação contra Zip Slip e links simbólicos |

Nenhum formato é convertido automaticamente.

---

## Segurança

- Autenticação por sessão (cookie `HttpOnly`, `SameSite=Lax`), senhas com BCrypt, proteção contra
  fixação de sessão e **CSRF** (padrão SPA do Spring Security: cookie `XSRF-TOKEN` + header `X-XSRF-TOKEN`).
- Todas as rotas `/api/**` exigem login (inclusive páginas e capas).
- **PathGuard:** todo acesso a disco é validado contra `MANGAVERSE_STORAGE_ALLOWED_ROOTS` com
  resolução de links simbólicos; bloqueia `../`, caminhos absolutos estranhos e prefixos enganosos.
- **Zip Slip:** entradas de arquivos compactados com `..`, caminhos absolutos ou links simbólicos são ignoradas/removidas.
- **Proxy de imagens** com lista de hosts permitidos (evita SSRF) e somente formatos raster (SVG é recusado).
- Validação de entrada (Bean Validation) e tratamento global de exceções com `ProblemDetail` (RFC 9457), sem vazar stack traces.
- Nada de bypass de DRM, paywall, CAPTCHA ou autenticação: só são baixados capítulos que a própria fonte
  disponibiliza publicamente; capítulos hospedados por editoras oficiais permanecem apenas como link.

---

## Testes

```bash
cd backend
./mvnw test
```

129 testes (JUnit 5 + AssertJ + Mockito). Os de integração usam **Testcontainers** com PostgreSQL 16
real e as migrations Flyway, portanto exigem Docker em execução. Nenhum teste acessa sites externos:
os provedores são exercitados com respostas HTTP simuladas.

| Área | Testes |
|---|---|
| CRUD da biblioteca, categorias, restrições de unicidade | `LibraryIntegrationTest` |
| Pesquisa, agregação e remoção de duplicatas | `SearchAggregatorTest` |
| Provedores com mocks (MangaDex, Comic Vine, Suwayomi) | `MangaDexProviderTest`, `ComicVineProviderTest`, `SuwayomiProviderTest` |
| Downloads (CBZ, fila, duplicidade, falha/retry, pausa, adoção de arquivo) | `DownloadIntegrationTest` |
| Monitoramento, notificações, download automático, vínculo com capítulo local | `MonitorIntegrationTest` |
| Busca de fontes extras para lacunas (MANGA Plus), sem duplicar origem, só com leitura funcionando | `SourceFinderIntegrationTest`, `SourceFinderServiceTest` |
| Nota de qualidade, teste real de leitura e seleção de extensões | `SourceScoreTest`, `SourceEvaluatorTest`, `SourceHunterServiceTest` |
| Caçada com Suwayomi simulado (instalar/desinstalar, cancelar, +18, reinício) | `SourceHuntIntegrationTest` |
| Busca em todas as extensões (ranking, sempre desinstala, cancelar, limite, uma por vez) | `ExtensionSearchIntegrationTest` |
| Filtro +18 por título em fontes "MIXED" (gêneros, nome, veredito salvo, modo +18) | `AdultTitlesRulesTest`, `AdultTitlesIntegrationTest` |
| Progresso de leitura e capítulo seguinte | `ReadingProgressIntegrationTest` |
| Leitura de CBZ, pasta, PDF, integridade do CBZ, CBR | `ArchiveReadersTest`, `LocalImportIntegrationTest` |
| Path traversal, Zip Slip, symlinks, SSRF, autenticação e CSRF | `PathGuardTest`, `SecurityAndApiIntegrationTest` |

Frontend: `cd frontend && npm run build` (inclui checagem de tipos `tsc`).

App para Windows: `cd desktop && ./build.sh` (roda os testes e monta o `.exe`; só precisa de Docker).

App Android: `cd mobile && ./gradlew :app:testDebugUnitTest` (nota das fontes e ordem da busca em extensões).

---

## API REST

Todas sob `/api`, autenticadas (exceto login/csrf). Respostas de erro seguem `ProblemDetail`.

| Método | Rota | Descrição |
|---|---|---|
| GET | `/auth/csrf` · POST `/auth/login` · POST `/auth/logout` · GET `/auth/me` · POST `/auth/password` | Autenticação |
| GET | `/search?q=&types=MANGA,COMIC&providers=` | Pesquisa global agregada |
| GET | `/explore?provider=&kind=POPULAR\|LATEST&page=` | Populares/recentes |
| GET | `/catalog/sources` · `/catalog/genres?provider=` · `/catalog/listing?provider=&kind=POPULAR\|LATEST\|GENRE&genre=&page=` | Catálogo do Explorar (fontes, categorias e listagens) |
| GET | `/titles/{providerCode}/{externalId}?lang=` | Detalhes direto da fonte |
| GET/POST/PATCH/DELETE | `/library`, `/library/{entryId}` | Biblioteca |
| POST | `/library/import` · GET `/library/browse?path=` | Importação local / navegador de pastas |
| GET/POST/DELETE | `/library/categories` | Categorias |
| POST | `/library/{entryId}/check` | Verificar novidades agora |
| GET | `/contents/{id}` · `/contents/{id}/cover` · `/contents/{id}/continue` | Título da biblioteca |
| POST/DELETE | `/contents/{id}/sources` | Vincular/desvincular fonte (ex.: Comic Vine) |
| POST | `/contents/{id}/refresh` · `/contents/{id}/chapters/read` | Atualizar capítulos / marcar lidos |
| POST | `/contents/{id}/find-sources` | Procurar e vincular a mesma obra em outras fontes (só as que passam no teste de leitura) |
| POST/GET/DELETE | `/contents/{id}/source-hunt` | Caçador de fontes: iniciar, ver progresso e ranking, cancelar |
| POST/GET/DELETE | `/extension-search` | Buscar um título em todas as extensões: iniciar (`{"query", "limit"}`; `limit` -1 = todas), ver progresso e ranking, cancelar |
| GET | `/reader/chapters/{id}` · `/reader/chapters/{id}/pages/{n}` | Leitor |
| PUT | `/reader/chapters/{id}/progress` | Salvar progresso |
| GET/POST | `/downloads`, `/downloads/summary`, `/downloads/content/{contentId}` | Fila de downloads |
| POST | `/downloads/{id}/pause\|resume\|cancel\|retry` · `/downloads/verify` · DELETE `/downloads/finished` | Controle |
| GET/PATCH | `/providers`, `/providers/{id}` · POST `/providers/health` | Provedores |
| GET/POST | `/sources/suwayomi`, `/sources/suwayomi/sync`, `/sources/suwayomi/extensions[...]`, `/sources/suwayomi/stores` | Suwayomi |
| GET/PUT | `/settings` · GET `/monitor` · POST `/monitor/run` | Configurações e monitoramento |
| GET | `/notifications` · POST `/notifications/seen` · GET `/dashboard` · GET `/images?src=` | Diversos |

---

## Limitações conhecidas e próximos passos

- **Comic Vine sem teste ao vivo** (sem chave disponível no desenvolvimento). Ao configurar a chave,
  confira a página *Fontes → Verificar disponibilidade*.
- **Usuário único na interface:** o banco já separa biblioteca, categorias e progresso por usuário,
  mas ainda não há tela de cadastro/gestão de usuários.
- **Filtros avançados das fontes do Suwayomi** (gênero, status etc.) não são expostos; a pesquisa usa só o texto.
- **Downloads do Suwayomi** são feitos pelo MangaVerse através do Suwayomi (mesmo mecanismo da extensão),
  e não pelo downloader interno do Suwayomi — motivo em `docs/suwayomi-schema.md`.
- Atualizações da interface usam *polling* (downloads a cada 1,5 s durante a atividade); não há WebSocket.
- Títulos apenas locais (sem fonte vinculada) não são monitorados automaticamente: use *Atualizar*
  para reescanear a pasta ou vincule uma fonte.
- EPUB não é suportado. Suporte a RAR5 depende da versão da ferramenta instalada (`bsdtar` ≥ 3.4 ou `unrar`).
- O Comic Vine não oferece downloads, por desenho: HQs precisam vir de arquivos locais ou de uma fonte
  do Suwayomi que as disponibilize.
