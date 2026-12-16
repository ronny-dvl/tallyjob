# Tallyjob

**Inteligência de carreira para organizar candidaturas e avaliar oportunidades profissionais.**

![Status: em desenvolvimento](https://img.shields.io/badge/status-em_desenvolvimento-yellow?style=flat-square)
[![Licença MIT](https://img.shields.io/badge/licen%C3%A7a-MIT-blue?style=flat-square)](LICENSE)

> 🚧 **Projeto em desenvolvimento, em fase inicial de estruturação.** As funcionalidades e a arquitetura descritas abaixo são planejadas e ainda não estão disponíveis para uso.

[Sobre](#sobre-o-projeto) · [Objetivos](#objetivos) · [Funcionalidades](#funcionalidades-planejadas) · [Tecnologias](#tecnologias-utilizadas) · [Fluxo](#fluxo-de-funcionamento) · [Status](#status-de-desenvolvimento)

## Sobre o projeto

O **Tallyjob** é uma plataforma pessoal de inteligência de carreira, análise de oportunidades profissionais e gerenciamento de candidaturas. Sua proposta é reunir informações sobre vagas, currículos e processos seletivos em um único lugar, apoiando decisões mais informadas durante a busca por oportunidades.

O projeto prevê o uso do **ChatGPT como analisador externo de vagas** e a integração com o **Muse para registros operacionais de candidaturas**, com importação JSON individual e em lote. Os [contratos de importação](contracts/README.md) documentam os formatos e as regras propostas; essas integrações ainda não estão implementadas.

A [arquitetura do MVP](docs/architecture.md) propõe um monólito modular com REST API. A [modelagem do banco](docs/database-design.md) documenta entidades, isolamento por usuário e regras de importação. Ambos são projetos para implementação futura.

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

**Stack planejada** — a adoção e a integração destas tecnologias ocorrerão ao longo do desenvolvimento.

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

O projeto está em **fase inicial de estruturação do repositório e documentação da proposta**. A aplicação, a extensão e as funcionalidades listadas ainda serão implementadas.

Prioridades previstas:

- [x] Definir os contratos JSON e a modelagem de dados do MVP (documentados; importação e persistência ainda não implementadas).
- [ ] Estruturar o backend e a persistência das candidaturas.
- [ ] Desenvolver a importação e as interfaces de acompanhamento.
- [ ] Evoluir os indicadores, as análises e a extensão de navegador.

As instruções de instalação e execução serão adicionadas quando houver uma versão executável validada.

## Licença MIT

Este projeto é distribuído sob a **licença MIT**. Consulte o arquivo [LICENSE](LICENSE) para conhecer os termos completos.
