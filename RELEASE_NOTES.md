# Notas de versão

## 2026-12-30 — Desligar o efeito de virar a página (web 0.12.0, Android 2.15.0, Windows 1.2.0)

### Novidades

- **Efeito ao virar a página**, nos ajustes do leitor (antes "Como a página vira"): Dobrar, Deslizar ou **Sem efeito**, em que
  a página troca na hora.

### Correções no Android

- **O aviso "Bloqueador detectado" voltava** no Mugiwaras Oficial e no Leitor de Mangás. O app não bloqueia anúncios: o
  próprio site recusa o arquivo que usa nesse teste, e a liberação dele vence em algumas horas. Agora o app percebe o
  aviso e abre o capítulo de novo sozinho, até duas vezes, sem precisar da seta circular.
- No Android 8 a 11, sair pelo botão voltar só esconde o app, e ele reabre na hora.

### Correções no Windows

- Ao sair do app, a janela do navegador usada na verificação dos sites volta a fechar junto (parou na 1.1.0).
- Um erro na tela agora encerra o app com um aviso, em vez de deixá-lo aberto sem janela.

## 2026-12-30 — Animações e abertura (web 0.11.0, Android 2.14.0, Windows 1.1.0)

### Novidades nos três

- **A página dobra como papel** nos modos Esq. → Dir. e Dir. → Esq. e segue o dedo ou o mouse. Nos ajustes do leitor dá para
  voltar a "Deslizar".
- **Quadro a quadro** (desligado por padrão, nos ajustes do leitor; tecla Q no computador): avançar passa pelos quadros antes
  de virar a página. Sem quadros reconhecíveis, a página aparece inteira.
- **Próximo capítulo arrastando:** no fim, continue arrastando até completar o anel e solte.
- **Miniatura da página** ao arrastar a barra do leitor.
- **Biblioteca em grade ou em lista**, com a escolha salva.
- **Desfazer** por 5 segundos ao remover do histórico, com as datas de leitura de volta.
- A capa voa da grade até a página do título, que ganha a cor dela.
- Com as animações desligadas no sistema, nada se desloca.

### Android

- **Abertura:** o ícone vira o livro da logo, que se abre e revela o Início. Só aparece com o app fechado.
- Aberto por uma notificação, o app vai direto para o título.
- Sem internet, avisa que os capítulos baixados estão prontos para ler.
- Boas-vindas, guia, novidades, pedido de notificações e atualização aparecem um de cada vez.
- A hora e a bateria ficam legíveis com o celular no modo claro.

### Windows

- **A janela aparece antes de o app terminar de carregar**, com a abertura.
- A barra lateral cabe inteira em janelas baixas.

### Atualizar a web

`docker compose up -d --build`. O banco não muda.

## 2026-12-27 — Dados numa pasta, sem exportar, e apagar tudo (Android 2.13.0)

### Novidades

- **Apagar todos os dados** (Ajustes → Dados). Apaga a biblioteca, o histórico, os ajustes, as extensões, os capítulos
  baixados e a cópia em `Documentos/MangaVerse`, e fecha o app. Pede confirmação e não dá para desfazer.

### Mudanças

- **Saíram "Salvar uma cópia" e "Recuperar backup".** O app continua gravando os dados sozinho em `Documentos/MangaVerse`.
  A pergunta sobre recuperar aparece só na primeira abertura depois de instalar.
- O arquivo recuperado passa a ser o da instalação nova, em vez de o app criar outro ao lado.

### Bom saber

- Uma cópia de uma instalação anterior que não foi recuperada continua na pasta: o Android só deixa apagá-la pelo
  gerenciador de arquivos.

## 2026-12-26 — Sites que bloqueiam apps abrem dentro do leitor (Android 2.12.0)

### Novidades

- **Sites que bloqueiam apps abrem dentro do leitor** (Mugiwaras Oficial, Leitor de Mangás). Em vez da tela "Capítulo
  bloqueado pelo site", o capítulo aparece na página do próprio site, com os anúncios e a verificação dele. Título,
  capítulo anterior e próximo, lista de capítulos, histórico e a marca de lido são do app.
- **Janelas abertas pelo site** aparecem por cima, com o botão para voltar ao capítulo. As que ele tenta abrir sem um
  toque são barradas.
- **Aviso de espera** quando a fonte demora a liberar o capítulo.

### Bom saber

- Cada capítulo novo desses sites pode levar até 20 segundos para abrir.
- Na primeira visita, o site pode avisar "Bloqueador detectado": toque em **Abrir de novo** (a seta circular na barra de
  cima).
- Baixar capítulos e os modos de leitura do app não funcionam nesses sites.

## 2026-12-26 — O que mudou e capítulos bloqueados pelo site (Android 2.11.0)

### Novidades

- **O que mudou.** Depois de atualizar, o app mostra uma vez uma janela com as novidades da versão (e das que foram
  puladas). Para rever: Ajustes → O que mudou. Os textos ficam em `ui/WhatsNew.kt`; um teste falha se a versão atual
  não tiver o seu.

### Correções

- **Capítulo com "HTTP error 403"** (Leitor de Mangás, Mugiwaras Oficial). Esses sites passaram a exigir verificação
  humana, uma espera com anúncio e uma chave para montar as páginas, que a extensão ainda não consegue obter. Em vez do
  erro cru, o leitor explica o que houve e oferece **Ler no site** (no navegador do app) ou **Procurar outra fonte**.

## 2026-12-26 — Avisos de capítulo novo, leitor com opções fixas e backup (web 0.10.0 e Android 2.10.0)

### Novidades

- **Backup que sobrevive à desinstalação (Android).** Ao sair do app, a biblioteca, o histórico, os capítulos lidos e os
  ajustes são salvos em `Documentos/MangaVerse`. Se você apagar o app e instalar de novo, ele pergunta na primeira
  abertura se quer recuperar: escolha o arquivo e tudo volta, inclusive as extensões, que são baixadas de novo. Em
  Ajustes → Backup dá para salvar uma cópia em outro lugar (como o Google Drive) ou recuperar quando quiser. Os
  capítulos baixados e as senhas de fontes não entram. O backup automático precisa do Android 10 ou mais novo.
- **Ler sem as opções.** O ícone de olho, na barra de cima do leitor, esconde as opções. Um botão flutuante fica sempre à
  vista para trazê-las de volta, e um toque em quase toda a tela também serve.
- **Remover do histórico** também o último mangá lido: no Android, no cartão "Lendo agora"; na web, em "Continuar
  lendo". Os capítulos continuam marcados como lidos.
- **Procurar agora**, em Ajustes → Notificações (Android), com a data e o resultado da última procura.

### Correções

- **Capítulos novos dos favoritos agora são avisados.**
  - Android: se o sistema interrompia a procura no meio, os capítulos já encontrados nunca viravam aviso. Agora cada um
    fica marcado até o aviso sair. O app também procura ao ser aberto, se passou da hora, e os Ajustes permitem liberar
    o MangaVerse da economia de bateria. A biblioteca mostra um alerta quando as notificações estão bloqueadas.
  - Web: favoritar um título não ligava o monitoramento, e nada era verificado. Agora liga, inclusive nos favoritos que
    já existiam. Dá para desligar na página da obra.
- **As opções do leitor não somem mais sozinhas** no Android.
- **Ao sair de um capítulo, a página da obra volta para ele**, e não para o topo. Se você trocou de capítulo dentro do
  leitor, ela vai até o último aberto.
- Uma fonte que falha e devolve a lista vazia não apaga mais os capítulos e o progresso do título.

### Atualizar

No Android, a 2.10.0 atualiza por cima da 2.8.1 e da 2.9.0 (mesma assinatura). Na web, `docker compose up -d --build`.

## 2026-12-20 — Previsão do próximo capítulo (web 0.9.0 e Android 2.9.0)

### Novidades

- **Previsão do próximo capítulo.** A página da obra mostra quando o próximo capítulo deve sair, por exemplo
  "Próximo capítulo: previsto para qui., 24 de dez. · ritmo semanal". As fontes não informam a data oficial, então ela
  é estimada pelas datas dos últimos lançamentos. Cada número de capítulo conta uma vez, na data em que apareceu
  primeiro, e capítulos lançados no mesmo dia contam como um lançamento só.
- Se a data prevista passa sem capítulo novo, aparece "atrasado" com a data que era esperada.
- A previsão não aparece quando o ritmo é irregular, quando há menos de 4 lançamentos com data, quando a obra está
  finalizada, cancelada ou em hiato, e quando ela está parada há muito tempo. Na web, a previsão segue a fonte e o
  idioma escolhidos na lista de capítulos.

### Atualizar

No Android, a 2.9.0 atualiza por cima da 2.8.1 (mesma assinatura).

## 2026-12-18 — Guia só na primeira abertura e leitura só no app (Android 2.8.1)

### Correções

- **Guia do app só na primeira abertura.** Antes, quem saía do guia pelo "voltar" ou fechava o app no meio via o guia
  de novo toda vez que abria o app. Agora ele aparece sozinho uma vez só, na primeira vez que o app é aberto no
  aparelho, e não aparece para quem atualizou de uma versão anterior. Para rever: Nori no topo do Início ou
  Ajustes → Guia do app.
- **Sem redirecionar para o site oficial.** Os capítulos da MangaDex que só existem no site da editora (MANGA Plus)
  não mandam mais para o navegador: o aviso oferece só procurar o título em outras fontes, para ler no próprio
  MangaVerse.

### Atualizar

No Android, a 2.8.1 atualiza por cima da 2.8.0 (mesma assinatura).

## 2026-12-18 — Visual novo, Nori e HQs Marvel e DC (web 0.8.0)

### Novidades

- **Nori na web.** O mascote do app Android agora aparece no login e apresenta o guia de primeiros passos. Para
  chamá-lo de novo, clique no rosto dele ao lado da busca, no topo.
- **Início renovado** (antes "Dashboard"): destaque de "Continuar lendo" com capa grande, botões Continuar e Ver obra,
  e uma faixa de números da biblioteca em que cada número leva à lista filtrada.
- **HQs Marvel e DC:** página nova no menu lateral com HQs das duas editoras, usando a pesquisa nas fontes instaladas.
- **Visual igual ao do app 2.8.0:** fonte de destaque nos títulos, fundo escuro azulado, cor **Coral** (nova padrão
  para quem nunca escolheu uma cor) e o ícone do livro aberto do app.
- **Menu lateral:** fecha com Esc e ao escolher um item; respeita a opção do sistema de reduzir animações.

### Atualizar

```bash
git pull
docker compose up -d --build frontend
```

Só o frontend muda.

## 2026-12-18 — Catálogo e navegação renovados, com o Nori no guia (Android 2.8.0)

### Novidades

- **Nori, o guia do app.** O guia da primeira abertura agora é apresentado pelo Nori, em balões de fala, com a etapa
  atual no topo ("3 de 8"). Para chamá-lo de novo, toque nele no topo do Início (no lugar do antigo ícone **?**) ou
  abra **Ajustes → Guia do app**.
- **Início renovado.** O destaque **Em alta** ganhou capa grande e título em destaque; deslize para ver o próximo e
  toque em "Ver tudo em alta" para a lista completa. O nome da fonte principal aparece direto no topo.
- **Navegação com animação.** As abas e as telas trocam com um deslize curto, e a aba ativa ganha um traço e um ícone
  em destaque.
- **Biblioteca:** quando o filtro não encontra nada, aparece um aviso com o botão "Limpar filtro".
- **Visual:** títulos em fonte de destaque, fundo escuro azulado, cor **Coral** (nova padrão para quem nunca escolheu
  uma cor; quem já escolheu continua com a sua) e ícone do app atualizado.

### Atualizar

No Android, a 2.8.0 atualiza por cima da 2.7.1 (mesma assinatura). O servidor web não muda.

## 2026-12-14 — Filtro +18 por título (web 0.7.1, Android 2.7.1)

### Correções

- **Hentai no Início/Explorar de fontes comuns.** Fontes como Nexus Mangás e Nexus Toons não são só de conteúdo
  adulto (o repositório as marca como "MIXED"), então não ficavam escondidas com o modo +18 desligado, e alguns
  títulos hentai apareciam no catálogo. Agora cada título dessas fontes é conferido pelos gêneros antes de aparecer
  (Hentai, Adulto, +18, Smut, Erótico, Pornográfico…; "Ecchi" e "Mature" não contam). O resultado fica salvo: cada
  título só é conferido uma vez. Na pesquisa valem os títulos já conferidos e o nome. Com o modo +18 ligado, nada muda.

### Atualizar

```bash
git pull
docker compose up -d --build backend frontend
```

A migração V6 do banco roda sozinha. No Android, a 2.7.1 atualiza por cima da 2.7.

## 2026-12-13 — Buscar em todas as extensões (web 0.7.0, Android 2.7)

### Novidades

- **Buscar em todas as extensões.** Digite o nome de um título e o MangaVerse procura nas fontes instaladas **e nas
  extensões que você ainda não instalou** (nos seus idiomas, pt-BR primeiro; sem +18 com o modo desligado). Mostra as
  que têm o título da melhor para a pior, com a nota de qualidade e o teste real de leitura. Toque em **Instalar** na
  melhor e depois em **Abrir**. As extensões testadas são desinstaladas; nada fica instalado sozinho.
  - Web: **Buscar em extensões** no menu lateral, ou o atalho na Pesquisa global.
  - Android: ícone de globo com lupa na aba Pesquisar (funciona mesmo sem nenhuma extensão instalada).
  - Escolha quantas extensões testar: 30, 60 ou todas. Dá para cancelar a qualquer momento.

### Atualizar

```bash
git pull
docker compose up -d --build backend frontend
```

A migração V5 do banco roda sozinha. O app Android 2.7 atualiza por cima da 2.6 (mesma assinatura).

## 2026-12-13 — Caçador de fontes com nota de qualidade (web 0.6.0, Android 2.6)

### Novidades

- **Caçar a melhor fonte.** Na página do título (web: ao lado de "Encontrar mais fontes"; Android: menu ⋮), o
  MangaVerse procura a obra nas fontes instaladas e **testa extensões ainda não instaladas** do repositório Keiyoushi,
  nos seus idiomas (pt-BR primeiro). Sem modo +18, extensões adultas ficam de fora. Mostra o progresso ao vivo e pode
  ser cancelada.
- **Nota de 0 a 100 por fonte**, com um **teste real de leitura**: a 1ª página do último capítulo é baixada de verdade.
  A nota soma cobertura (40), atualização (20), leitura (15), idioma (15) e velocidade (10). Se a leitura falhar, a
  nota fica no máximo 20 e o motivo aparece (Cloudflare, tempo esgotado, 404, imagem vazia…).
- **Ranking para escolher.** As extensões boas ficam instaladas, mas nada é trocado sozinho: **Usar esta fonte**
  vincula (web) ou migra o título com os capítulos lidos (Android). As reprovadas têm **Desinstalar**. As sem a obra ou
  com nota baixa são removidas automaticamente; as que você já tinha nunca são removidas.
- **Encontrar mais fontes** agora só vincula fontes cuja leitura funcionou e reconhece a obra também pelos títulos
  alternativos.

### Correções

- Leitor web: o próximo capítulo volta a preferir o mesmo idioma quando a mesma fonte tem várias versões (ex.:
  MangaDex em pt-br e en).

### Atualizar

```bash
git pull
docker compose up -d --build backend frontend
```

A migração V4 do banco roda sozinha na inicialização. O app Android se atualiza sozinho pela release `mobile-v2.6`.

## 2026-11-02 — Tradução local de HQs e exportação em CBZ

Branch `develop`. A tradução com IA na GPU NVIDIA está separada, na branch
`feature/traducao-gpu` (veja [Tradução com IA na GPU](#tradução-com-ia-na-gpu-opcional)).

### Novidades

- **Tradução de HQs inglês → português, 100% local.** Na lista de edições ou no leitor, clique em
  **Traduzir → Preparar tradução**. O serviço `translator` encontra os balões, lê o texto, traduz e
  reescreve dentro do balão com fonte de quadrinhos. Nenhuma imagem sai do seu computador. O original
  é preservado; no leitor, alterne entre **Português / Original**.
- **Traduzir novamente.** Refaz uma edição já traduzida (por exemplo, depois de uma atualização do
  tradutor): **Traduzir → Traduzir novamente → Confirmar**.
- **Salvar ou baixar a edição traduzida em CBZ.** Com a edição pronta: **Salvar em pasta** (você escolhe
  a pasta na hora) ou **Baixar** pelo navegador.
- **Núcleos da CPU para o tradutor.** Em **Configurações → Tradução**, escolha quantos núcleos ele usa.
  Mais núcleos traduzem mais rápido, mas deixam o computador mais ocupado.
- **Tradutor desliga sozinho.** Os modelos (1 a 4 GB de RAM) são descarregados 5 minutos após a última
  página; parado, o serviço usa poucos MB e nenhuma CPU.

### Correções

- Fontes protegidas pelo Cloudflare (ex.: readcomicsonline): mais tempo para o Byparr resolver o
  desafio, que às vezes leva quase 2 minutos.
- Janelas (como a de tradução) não ficam mais embaixo da barra de filtros da página.
- Tradutor: balões que não eram traduzidos, linhas de balão partidas ao meio, fachadas escuras tratadas
  como balão preto, `?!` lido como `Z:`, aspas e travessões soltos vindos do OCR.

### Como rodar

Requisitos: Docker 24+ com Docker Compose v2, uns 6 GB livres em disco e internet no primeiro uso
(para baixar os modelos de tradução).

```bash
git clone https://github.com/lucas-mcarvalho/mangaverse.git
cd mangaverse
git switch develop
cp .env.example .env
# edite .env: POSTGRES_PASSWORD, MANGAVERSE_ADMIN_PASSWORD e as pastas da biblioteca
mkdir -p data/library data/extra
docker compose up -d --build
```

Acesse **http://localhost:5180**. Para usar no celular ou em outro computador da rede, defina
`FRONTEND_BIND=0.0.0.0` no `.env`, rode `docker compose up -d frontend` e acesse
`http://IP-DO-COMPUTADOR:5180`.

Na primeira inicialização o tradutor baixa os modelos para o volume `translation_models`. Acompanhe e
espere a mensagem **Tradutor local pronto** antes de traduzir:

```bash
docker compose logs -f translator
```

Já tem o projeto rodando? Atualize com:

```bash
git switch develop && git pull
docker compose up -d --build
```

Edições traduzidas antes desta versão continuam disponíveis; use **Traduzir novamente** para
aproveitar as correções do tradutor.

### Tempo de tradução

Na CPU, com 4 núcleos, cerca de 6 a 8 s por página (uma edição de 36 páginas leva uns 4 a 5 minutos).
Antes de traduzir, cada página é baixada da fonte. Na primeira vez que uma fonte com Cloudflare é
acessada depois de reiniciar o Docker, a resposta pode levar perto de 2 minutos; se der erro de
Cloudflare, espere uns 2 minutos e tente de novo — o Byparr continua resolvendo em segundo plano e a
próxima tentativa passa direto.

### Tradução com IA na GPU (opcional)

A branch `feature/traducao-gpu` troca o tradutor Argos por uma IA local (`qwen3:4b-instruct`, via
Ollama) que traduz a página inteira de uma vez, com contexto: menos inconsistências, gírias traduzidas
pelo sentido e nomes preservados. Ela fica fora da `develop` e da `main`; use se tiver uma GPU NVIDIA
com 6 GB ou mais.

1. Instale o NVIDIA Container Toolkit no host (Arch Linux; outras distribuições: veja a documentação
   da NVIDIA):

   ```bash
   sudo pacman -S nvidia-container-toolkit
   sudo nvidia-ctk runtime configure --runtime=docker
   sudo systemctl restart docker
   ```

2. Troque de branch e suba com o arquivo da GPU (a primeira vez baixa uns 20 GB entre imagens com CUDA
   e o modelo):

   ```bash
   git switch feature/traducao-gpu
   docker compose -f docker-compose.yml -f docker-compose.gpu.yml up -d --build
   ```

   Para não precisar repetir o `-f`, adicione ao `.env`:
   `COMPOSE_FILE=docker-compose.yml:docker-compose.gpu.yml`.

3. Na GPU, cada página leva de 5 a 10 s. Sem GPU a branch funciona, mas a IA roda na CPU (uns 45 s por
   página). Se o Ollama não responder, o tradutor usa o Argos automaticamente.

Para voltar à versão sem IA:

```bash
git switch develop
docker compose up -d --build --remove-orphans
```

### Limitações conhecidas

- Tradução automática: letras muito estilizadas, onomatopeias e texto sobre o desenho podem ficar em
  inglês ou com erros.
- A tradução depende de a fonte entregar as páginas; fontes com Cloudflare podem falhar na primeira
  tentativa após reiniciar.
