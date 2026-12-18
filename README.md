# Tallyjob

**Inteligência de carreira para organizar candidaturas e avaliar oportunidades profissionais.**

![Status: em desenvolvimento](https://img.shields.io/badge/status-em_desenvolvimento-yellow?style=flat-square)
[![Licença MIT](https://img.shields.io/badge/licen%C3%A7a-MIT-blue?style=flat-square)](LICENSE)

> 🚧 **Projeto em desenvolvimento.** O backend possui persistência das nove entidades, recepção/validação interna de arquivos JSON e endpoint de saúde. Aplicação dos registros ao domínio, autenticação e interface ainda são planejadas.

[Sobre](#sobre-o-projeto) · [Objetivos](#objetivos) · [Funcionalidades](#funcionalidades-planejadas) · [Tecnologias](#tecnologias-utilizadas) · [Fluxo](#fluxo-de-funcionamento) · [Status](#status-de-desenvolvimento)

## Sobre o projeto

O **Tallyjob** é uma plataforma pessoal de inteligência de carreira, análise de oportunidades profissionais e gerenciamento de candidaturas. Sua proposta é reunir informações sobre vagas, currículos e processos seletivos em um único lugar, apoiando decisões mais informadas durante a busca por oportunidades.

O projeto prevê o uso do **ChatGPT como analisador externo de vagas** e do **Muse para registros operacionais de candidaturas**, com JSON individual e em lote. Os [contratos de importação](contracts/README.md) definem os formatos; a [recepção e validação interna](docs/json-import-validation.md) já está implementada. A aplicação desses registros às vagas e candidaturas ainda será desenvolvida.

A [arquitetura do MVP](docs/architecture.md) propõe um monólito modular com REST API. A [modelagem do banco](docs/database-design.md) documenta entidades, isolamento por usuário e regras de importação. A persistência e a recepção com validação estão implementadas; processamento de domínio e APIs de negócio permanecem planejados.

## Problema que o projeto busca resolver

A busca por uma nova oportunidade costuma distribuir informações entre sites de vagas, diferentes versões de currículo e anotações sobre processos seletivos. Essa fragmentação dificulta acompanhar candidaturas, avaliar a aderência a uma vaga e entender quais estratégias trazem resultados.

O Tallyjob busca tornar esse acompanhamento mais organizado e facilitar a identificação de oportunidades compatíveis e competências a desenvolver.

## Objetivos

- Centralizar o histórico de candidaturas e o andamento dos processos seletivos.
- Apoiar a avaliação de compatibilidade entre requisitos de vagas e currículos.
- Ajudar a escolher o currículo mais adequado para cada oportunidade.
- Oferecer indicadores por plataforma e por currículo para orientar a estratégia de candidatura.
- Evidenciar lacunas de competências e apoiar o planejamento de desenvolvimento profissional.

## Funcionalidades planejadas

Todos os itens a seguir fazem parte do planejamento; não representam funcionalidades já implementadas.

| Área | Funcionalidades previstas |
| --- | --- |
| Análise de oportunidades | Análise de compatibilidade curricular, recomendação do currículo mais adequado e identificação de lacunas de competências. |
| Importação de dados | Importação individual de análises do ChatGPT e em lote de registros operacionais do Muse, em JSON. |
| Gestão de candidaturas | Registro e acompanhamento de candidaturas e processos seletivos, com visualizações em tabela e Kanban. |
| Indicadores de carreira | Indicadores de desempenho por plataforma de candidatura e por currículo utilizado. |
| Experiência de uso | Dashboard responsivo e temas claro e escuro. |
| Navegador | Extensão para navegadores Chromium para apoiar a coleta de informações sobre vagas. |

## Tecnologias utilizadas

**Stack do MVP** — o backend inicial utiliza Java 21, Spring Boot 3.5.16, Maven 3.9.11 via Wrapper 3.3.4, Spring Data JPA, Bean Validation, PostgreSQL 17, Flyway e Actuator. React, TypeScript e as integrações funcionais permanecem planejados. O Spring Boot gerencia as versões das dependências do backend.

![Java 21](https://img.shields.io/badge/Java-21-ED8B00?style=flat-square)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-6DB33F?style=flat-square&logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1?style=flat-square&logo=postgresql&logoColor=white)
![React](https://img.shields.io/badge/React-20232A?style=flat-square&logo=react&logoColor=61DAFB)
![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=flat-square&logo=typescript&logoColor=white)

| Camada | Tecnologias e papel previsto |
| --- | --- |
| Backend | Java 21, Spring Boot, Maven e Spring Data JPA em um monólito modular com REST API. |
| Persistência | PostgreSQL, Flyway e UUIDs internos, com isolamento dos dados por usuário. |
| Frontend | React e TypeScript para o dashboard e as interfaces de acompanhamento. |
| Extensão de navegador | Extensão compatível com Chromium para apoiar a coleta de dados de oportunidades. |
| Análise externa | ChatGPT para analisar vagas em relação aos currículos fornecidos. |
| Intercâmbio de dados | REST API para comunicação com o backend e JSON para importação e troca de registros. |
| Desenvolvimento local | Docker Compose planejado para os serviços locais. |

## Fluxo de funcionamento

**Fluxo proposto**, sujeito a ajustes durante a implementação:

```mermaid
flowchart TD
    A[Selecionar uma oportunidade] --> B[Reunir os dados da vaga]
    X[Extensão Chromium planejada] -. Apoio à coleta .-> B
    B --> C[Analisar vaga e currículos no ChatGPT externo]
    C --> D[Preparar um registro JSON da análise]
    D --> E[Importar e revisar o registro no Tallyjob]
    E --> F[Acompanhar a candidatura em tabela ou Kanban]
    F --> G[Consultar indicadores e lacunas de competências]
```

A análise no ChatGPT é uma etapa externa à plataforma. O fluxo planejado utiliza a importação individual de JSON para trazer os resultados ao Tallyjob. Também está prevista uma entrada em lote de candidaturas operacionais do Muse, sem pressupor análise curricular ou autoria do envio pela IA. Ambos os fluxos ainda serão implementados.

## Status de desenvolvimento

O projeto possui um **backend inicial executável**, sem autenticação ou API de usuários. A extensão, o frontend, as importações e as funcionalidades de carreira ainda serão implementados.

Prioridades previstas:

- [x] Definir os contratos JSON e a modelagem de dados do MVP (processamento das importações ainda não implementado).
- [x] Inicializar o backend, PostgreSQL local, migration de `users` e endpoint de saúde.
- [x] Implementar a persistência de vagas, currículos, versões e candidaturas, com referências por usuário.
- [x] Persistir lotes, itens, snapshots de análise e histórico das candidaturas.
- [x] Receber e validar arquivos JSON do ChatGPT e Muse, com hashes e idempotência por usuário.
- [ ] Implementar serviços de negócio e gravação transacional dos efeitos das importações.
- [ ] Desenvolver a importação e as interfaces de acompanhamento.
- [ ] Evoluir os indicadores, as análises e a extensão de navegador.

## Executar o backend localmente

Pré-requisitos: **JDK 21** no `JAVA_HOME`/`PATH`, Docker com Compose v2 e suporte a contêineres Linux, além de acesso à internet no primeiro build para baixar Maven, dependências e imagens. Não é necessário instalar Maven separadamente. No Windows, inicie o Docker Desktop antes de continuar.

### 1. Configurar o ambiente

Na raiz do repositório, copie o exemplo sem sobrescrever um `.env` já existente e substitua `POSTGRES_PASSWORD` por uma senha de desenvolvimento escolhida localmente. O exemplo contém apenas um marcador, não uma credencial real.

Windows (PowerShell):

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
notepad .env
docker compose up -d --wait postgres
```

Linux/macOS:

```sh
[ -f .env ] || cp .env.example .env
# Edite .env e substitua POSTGRES_PASSWORD antes de subir o banco.
docker compose up -d --wait postgres
```

Use entradas simples `KEY=value`, sem aspas ou expressões de shell, conforme o exemplo. O Compose lê `.env`; o Spring Boot também o lê como propriedades quando executado da raiz ou de `backend/`. Variáveis de ambiente do processo podem substituir os valores. Configure `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`, `POSTGRES_HOST`, `POSTGRES_PORT` e, opcionalmente, `BACKEND_PORT`.

O serviço PostgreSQL usa `postgres:17-alpine`, publica a porta somente em `127.0.0.1` e mantém os dados em volume nomeado. Alterar credenciais no `.env` não altera usuários de um volume já inicializado. O backend roda no JDK local; não há contêiner do backend nesta etapa.

### 2. Compilar e iniciar

Windows (PowerShell):

```powershell
Set-Location backend
.\mvnw.cmd clean package
.\mvnw.cmd spring-boot:run
```

Linux/macOS:

```sh
cd backend
./mvnw clean package
./mvnw spring-boot:run
```

O Wrapper verifica o SHA-256 da distribuição Maven. O Flyway aplica V1–V9 antes da inicialização JPA; Hibernate usa `ddl-auto=validate`, sem criar tabelas. As nove tabelas de domínio são `users`, `jobs`, `resumes`, `resume_versions`, `applications`, `import_batches`, `import_items`, `job_analyses` e `application_history`; `flyway_schema_history` é técnica. V1–V5 permanecem intactas. Entidades e repositórios ficam nos pacotes `internal` dos módulos, sem controllers ou APIs de domínio.

As leituras dos novos repositórios exigem `user_id`; FKs compostas impedem associações entre proprietários e há uma candidatura por usuário/vaga. Identidades são rejeitadas, sem truncamento, acima de 255 bytes UTF-8 (`external_id`), 2048 bytes (`canonical_url`) e 128 bytes (`external_ref`, também na referência de currículo usado). Versões de currículo são imutáveis no JPA; datas desconhecidas e versões não identificadas permanecem nulas. Autenticação, canonicalização, revisão de conflitos e importação ainda não foram implementadas.

As novas tabelas preservam payload original e proposta normalizada separadamente em JSONB. A recepção interna calcula hashes SHA-256 dos bytes originais e do JSON canonicalizado com precisão arbitrária, validando os schemas pelo NetworkNT 1.5.9. Há unicidade por usuário/arquivo e por usuário/efeito aplicado. Triggers protegem as fontes originais, itens importados e snapshots. O serviço não cria vagas, candidaturas, análises ou histórico automaticamente.

Limites de recepção: 5 MiB por arquivo, 500 registros Muse, 255 bytes UTF-8 no ID externo do lote e profundidade 128, com rejeição de chaves duplicadas. Os bytes aceitos são preservados em `.tallyjob/imports` (ou `TALLYJOB_IMPORT_STORAGE`), ignorado pelo Git e sem exposição HTTP. O [guia de validação](docs/json-import-validation.md) descreve a API interna, estados, canonicalização, limites adicionais e casos encaminhados à revisão. Ainda não existe endpoint de upload.

### 3. Conferir a saúde e encerrar

Em outro terminal, com a configuração padrão:

```powershell
Invoke-RestMethod http://127.0.0.1:8080/actuator/health
```

Ou `curl http://127.0.0.1:8080/actuator/health` no Linux/macOS. A resposta esperada é `{"status":"UP"}`, sem detalhes internos. Apenas `health` está exposto pelo Actuator; a aplicação escuta em `127.0.0.1` por padrão. Encerre o backend com `Ctrl+C` e execute `docker compose down` na raiz para parar o banco preservando o volume.

### Testes

Na pasta `backend/`, execute:

| Verificação | Windows (PowerShell) | Linux/macOS |
| --- | --- | --- |
| Testes unitários, sem Docker | `.\mvnw.cmd test` | `./mvnw test` |
| Build e todos os testes, com Docker | `.\mvnw.cmd clean verify` | `./mvnw clean verify` |

Os testes de integração `*IT` usam Maven Failsafe e Testcontainers com PostgreSQL 17 descartável, independente do volume local e das credenciais de `.env`. Verificam Flyway V1–V9 e atualização desde V5, JPA, JSONB, datas, concorrência otimista, limites ASCII/multibyte, duplicidades, referências entre usuários, currículo/versão, índices e imutabilidade por SQL. Incluem disputa concorrente pelo mesmo hash de efeito, preservação de fontes, estados de importação, endpoint de saúde e ausência de APIs de domínio. `verify` exige Docker disponível e não ignora automaticamente testes indisponíveis; `package` executa os unitários e empacota, mas não executa os testes de integração. A suíte não usa banco em memória como substituto do PostgreSQL.

A suíte também cobre os dois schemas com formatos habilitados, hashes determinísticos sem perda numérica, arquivos inválidos, lotes parcialmente válidos, limites, armazenamento dos bytes originais, recepções concorrentes e ausência de efeitos nas tabelas de domínio. As cópias classpath dos contratos são conferidas contra os arquivos originais.

## Licença MIT

Este projeto é distribuído sob a **licença MIT**. Consulte o arquivo [LICENSE](LICENSE) para conhecer os termos completos.
