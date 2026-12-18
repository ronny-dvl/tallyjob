# Arquitetura do MVP

**Arquitetura alvo do MVP, parcialmente implementada.** O monólito modular já possui backend executável e persistência das nove entidades do MVP em PostgreSQL. APIs de domínio e os fluxos abaixo permanecem planejados. A modelagem está em [database-design.md](database-design.md); os formatos externos estão em [contracts](../contracts/README.md).

## Componentes

| Componente | Decisão e responsabilidade |
| --- | --- |
| Backend | Java 21, Spring Boot e Maven; serviços de aplicação delimitam transações e coordenam os módulos. |
| Persistência | Spring Data JPA e PostgreSQL; UUID gerado pela aplicação para identificadores internos. Flyway versionará o schema; JPA deverá validá-lo, sem criar ou atualizar tabelas automaticamente. |
| Interface | React e TypeScript, consumindo a REST API com DTOs próprios. Entidades JPA e payloads externos não serão o contrato público da API. |
| Desenvolvimento local | Compose já executa PostgreSQL com volume persistente e healthcheck; o backend roda no JDK local. Contêiner do backend e frontend permanecem futuros. Configuração por ambiente e comandos no README. |
| Assistência externa | ChatGPT e Muse fornecem arquivos de entrada; o MVP não depende de chamadas automáticas a essas IAs nem executa candidaturas. |

## Módulos do backend

| Módulo | Dados e operações |
| --- | --- |
| Identidade | Usuários e contexto autenticado; preparação para isolamento dos dados. |
| Oportunidades | Vagas, identidade externa, canonicalização e decisões de salvar ou descartar. |
| Candidaturas | Envio confirmado, evolução do processo e histórico. |
| Currículos | Currículos lógicos e versões imutáveis explicitamente identificadas. |
| Análises | Avaliações da vaga, recomendações e detalhes flexíveis de compatibilidade. |
| Importações | Adaptadores por contrato/versão, validação, proveniência, idempotência e revisão de conflitos. |
| Indicadores | Consultas de leitura por plataforma, currículo e estado, sem modificar dados dos demais módulos. |

Cada módulo expõe serviços e DTOs internos. Repositórios e entidades ficam encapsulados no módulo proprietário; importações coordenam operações por serviços, sem gravar diretamente em repositórios de outros módulos. O MVP usará transações locais, sem mensageria ou microsserviços.

## Isolamento e API

- O usuário autenticado determina `user_id`; o cliente não pode escolher o proprietário por payload. Toda leitura, alteração, associação e consulta de indicadores deve filtrar pelo usuário.
- UUID não é autorização. Chaves estrangeiras compostas também impedirão associações entre dados de usuários diferentes. O acesso ao banco será exclusivo do backend; eventual RLS poderá reforçar o isolamento em evolução futura.
- A REST API deverá oferecer recursos de vagas, candidaturas, currículos, análises e importações/revisões. Paginação, filtros e erros estruturados deverão incluir caminhos dos campos inválidos, sem expor payloads pessoais nos logs.
- Atualizações concorrentes dos agregados mutáveis usarão versão otimista. Uma mudança de estado gravará a candidatura e seu histórico na mesma transação.

## Pipeline de importação

1. Receber o arquivo para o usuário autenticado, impor limites de tamanho/quantidade e identificar contrato e versão. Não escolher formato somente pelo nome do arquivo.
2. Validar a sintaxe JSON e, separadamente, a estrutura do envelope: metadados obrigatórios, versão e presença/tipo do array `applications`, sem incluir nessa decisão a validade de cada elemento. JSON ilegível ou envelope inválido bloqueia todo o lote. Formato não identificado será registrado como `contract_type = UNKNOWN`, sem importação automática.
3. Com envelope válido, validar cada item individualmente com o JSON Schema Draft 2020-12 correspondente e verificadores de formatos habilitados. Registrar o item inválido e seus erros separadamente, sem aplicar seus dados nem bloquear os demais itens válidos. Persistir lote, itens, hashes e resultados de cada etapa. O JSON individual do ChatGPT será tratado internamente como lote de um item, sem alterar seu formato externo.
4. Normalizar por adaptadores, mantendo payload e proveniência. Resolver a identidade da vaga e a informação do currículo; dados ambíguos não serão inferidos.
5. Aplicar validações de negócio por item. Uma estrutura válida não comprova confirmação real: Muse com `confirmedByUser: false`, conflito de IDs, autoria contraditória ou confirmação insuficiente seguirá para revisão. A ausência de autoria no ChatGPT permanecerá desconhecida, sem impedir por si só um envio devidamente confirmado.
6. Simulações ficam em `import_items`, sem materializar vagas, análises ou candidaturas de produção. `ANALYZED` e `SKIPPED` podem salvar a vaga e a análise, mas não criam uma candidatura. Muse pode criar uma candidatura sem análise.
7. Para itens elegíveis, aplicar vaga, análise opcional, candidatura opcional, histórico e resultado do item numa transação por item. Com envelope válido, falhas estruturais ou de negócio de um item não bloqueiam os demais; o lote pode terminar parcialmente importado. A separação entre validação do envelope e dos itens será feita pelo importador, preservando os schemas existentes.

Retentativas usam hashes, unicidade e transações; não apenas verificações prévias em memória. Repetições não duplicam efeitos. Atualizações preservam dados conhecidos, decisões manuais e estados mais recentes. A política detalhada está na [modelagem](database-design.md#identidade-importação-e-atualizações).

## Limites desta etapa

Os módulos de oportunidades, currículos e candidaturas contêm entidades, enums e repositórios em seus pacotes `internal`. `shared.persistence` fornece UUID, proprietário imutável, timestamps, versionamento dos agregados mutáveis e uma interface de repositório sem consultas globais ou operações de exclusão. As referências entre módulos são UUIDs; integridade de proprietário e currículo/versão é imposta pelas FKs compostas no banco.

Importações e análises também possuem persistência em seus módulos `internal`, e candidaturas incluem o histórico. Lotes/itens reutilizam `MutableTenantEntity` e versionamento otimista; análises/histórico usam `TenantEntity` e `@Immutable`, sem setters, com bloqueio adicional de `UPDATE`/`DELETE` por triggers PostgreSQL. Payloads de origem não são substituídos por propostas de normalização. As constraints de hashes não calculam nem verificam o hash contra o conteúdo: isso caberá ao processador futuro.

Repositórios são uma API interna para futuros serviços confiáveis, não uma fronteira de autenticação. Ainda não há autenticação, RLS, controllers, armazenamento de arquivos ou importador; os testes fornecem proprietários sintéticos explicitamente. As tabelas estão prontas para histórico e resultados, mas atualizações do processo e gravação atômica de efeitos/histórico serão responsabilidade dos futuros serviços. O pipeline descrito acima não é executado pelas entidades.

Os limites de identidade estão definidos na modelagem. Canonicalizadores por plataforma, demais limites operacionais e biblioteca Java de JSON Schema ainda serão escolhidos. Nenhum contrato JSON foi alterado e nenhuma credencial ou dado pessoal integra esta implementação.
