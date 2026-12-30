# Tallyjob

[![Licença MIT](https://img.shields.io/badge/licen%C3%A7a-MIT-blue?style=flat-square)](LICENSE)

## Visão geral

O **Tallyjob** é um painel pessoal para importar análises JSON de vagas, gerenciar currículos e versões, acompanhar candidaturas em Kanban e visualizar métricas de desempenho e lacunas de competências.

## Stack

- **Backend:** Java 21, Spring Boot 3.5, Spring Security (JWT HS256), Spring Data JPA, Flyway
- **Banco de dados:** PostgreSQL 17 (Docker Compose)
- **Testes:** JUnit 5, MockMvc, Testcontainers
- **Frontend:** React e TypeScript *(em andamento)*

## Estrutura do repositório

| Caminho | Descrição |
| --- | --- |
| `backend/` | Monólito modular em Java/Spring Boot (API REST, persistência, importação JSON e indicadores) |
| `contracts/` | Schemas JSON Draft 2020-12 e template de importação (ChatGPT e Muse) |
| `docs/` | Documentação de arquitetura, modelagem do banco e validação de importações |
| `compose.yaml` | Definição do serviço PostgreSQL 17 local |

## Execução local rápida

### Pré-requisitos

- Java 21
- Docker Desktop (ou Docker Engine com Compose)

### 1. Configurar o `.env` local

Crie um arquivo `.env` na raiz do repositório (ignorado pelo Git) definindo as variáveis necessárias:

- `POSTGRES_HOST`
- `POSTGRES_PORT`
- `POSTGRES_DB`
- `POSTGRES_USER`
- `POSTGRES_PASSWORD`
- `TALLYJOB_AUTH_USERNAME`
- `TALLYJOB_AUTH_PASSWORD_HASH` (hash BCrypt)
- `TALLYJOB_JWT_SECRET` (mínimo de 32 bytes UTF-8)
- `TALLYJOB_SWAGGER_ENABLED` (`true` para habilitar Swagger UI localmente)

### 2. Subir o banco de dados

```powershell
docker compose up -d
```

### 3. Executar o backend

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

### 4. Executar a suíte de testes

```powershell
cd backend
.\mvnw.cmd verify
```

## Documentação

- [Arquitetura](docs/architecture.md)
- [Modelagem do banco](docs/database-design.md)
- [Validação de importação JSON](docs/json-import-validation.md)
- [Contratos de importação](contracts/README.md)
