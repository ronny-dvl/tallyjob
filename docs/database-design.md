# Modelagem do banco do MVP

**Camada de persistência do MVP implementada em PostgreSQL.** V1–V9 cobrem as nove tabelas abaixo; a recepção e validação de arquivos já grava lotes e itens. Aplicação dos registros ao domínio e autenticação permanecem planejadas. Referências: [arquitetura](architecture.md), [validação JSON](json-import-validation.md) e [contratos](../contracts/README.md).

## Convenções e isolamento

- `id uuid` é a PK de cada tabela, gerada pela aplicação. Todos os dados de domínio pertencem a um usuário; as oito tabelas dependentes possuem `user_id uuid NOT NULL → users.id` e `UNIQUE (user_id, id)` para referências compostas.
- Nas tabelas abaixo, **NN** significa `NOT NULL`; **N** permite `NULL`. Campos agrupados têm o mesmo tipo e nulabilidade. Não há valores fictícios para completar campos N.
- Todas as FKs entre tabelas de domínio usam `(user_id, referência) → (user_id, id)`, com `ON DELETE RESTRICT`. Isso impede relações entre proprietários diferentes. Remoção definitiva de dados exigirá procedimento explícito; não haverá cascata que apague histórico silenciosamente.
- Todas possuem `created_at timestamptz NN`, instante de persistência atribuído pelo sistema. `users`, `jobs`, `applications`, `resumes`, `import_batches` e `import_items` também possuem `updated_at timestamptz NN` e `lock_version bigint NN`, inicialmente zero, para concorrência otimista. Esses instantes não substituem datas dos fatos importados.
- Códigos de estado usam `text` com `CHECK` para os conjuntos documentados. `UNKNOWN` é código explícito quando previsto; ausência de valor conhecido usa `NULL`. Não usar strings vazias como identidade.
- Objetos de proveniência `field_sources jsonb NN`, inicialmente `{}`, mapeiam campos para item de origem ou edição manual, incluindo instante e responsável autenticado. Dados originais permanecem nos itens; a proveniência não determina autoria do envio.

## Entidades e campos

### users

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| auth_subject | text | NN | Identificador estável de autenticação; único. Não é um e-mail público. |
| display_name | text | N | Nome de apresentação opcional. |
| active | boolean | NN | Controla acesso, inicialmente `true`; não apaga dados. |

O mecanismo de autenticação ainda será escolhido. O MVP não modela armazenamento de senhas nesta etapa.

### jobs

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| company, title, location | text | N | Preservar desconhecidos; empresa não é chave da vaga. |
| source_platform | text | NN | Enum de plataformas dos contratos, incluindo `UNKNOWN`. |
| external_id | text | N | ID nativo da vaga na origem; não é ID da candidatura. |
| job_url, canonical_url | text | N | URL original e identidade canônica validada. |
| work_model, seniority | text | NN | Enums dos contratos; desconhecido é `UNKNOWN`. |
| employment_type, work_schedule | text | N | Texto aberto; vínculo e jornada separados. |
| posted_on | date | N | Data absoluta conhecida, sem estimar a partir da relativa. |
| posted_at_relative, description | text | N | Conteúdo original sem criação de datas. |
| salary | jsonb | N | Preserva tipo flexível; não confundir salário da vaga com pretensão. |
| responsibilities, required_qualifications, preferred_qualifications, benefits | jsonb | NN | Arrays de textos, inicialmente `[]`; validar estrutura no adaptador. |
| disposition | text | N | `SAVED` ou `SKIPPED` para organização da vaga, não estado de candidatura. |
| field_sources | jsonb | NN | Proveniência por campo. |

### applications

Uma candidatura real por `(user_id, job_id)`; a vaga pode existir sem candidatura e sem análise.

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| job_id | uuid | NN | FK → jobs. |
| status | text | NN | Apenas os oito estados definidos adiante. |
| application_platform | text | NN | Enum de plataformas, incluindo `UNKNOWN`; independente da origem da vaga. |
| external_application_id, application_url | text | N | Identidade e URL do envio, quando disponíveis. |
| assisted_ai_provider | text | NN | `OPENAI`, `GOOGLE`, `ANTHROPIC`, `MUSE`, `OTHER`, `UNKNOWN`; não determina autoria. |
| application_actor | text | N | `USER` ou `MUSE` quando explícito; `NULL` se não registrado. |
| used_resume_external_ref | text | N | Referência original como `01`/`02`, sem convertê-la em UUID ou versão. |
| used_resume_id | uuid | N | FK → resumes, apenas após resolução confiável. |
| used_resume_version_id | uuid | N | FK → resume_versions, somente com identificação explícita da versão usada. |
| applied_on | date | N | Data do envio conhecida; nunca meia-noite inventada em timestamp. |
| confirmed_by_user | boolean | NN | `CHECK = true`: só materializar envio com confirmação suficiente. |
| simulated | boolean | NN | `CHECK = false`: simulações permanecem nos itens de importação. |
| confirmation_evidence | text | N | Evidência disponível; ausência não será preenchida artificialmente. |
| salary_expectation | bigint | N | Inteiro original do Muse, `CHECK >= 0`; unidade/período ainda não definidos. |
| currency | text | N | `BRL` no Muse atual; não inferir moeda de outros formatos. |
| field_sources | jsonb | NN | Proveniência e correções preservadas. |

Uma versão usada exige `used_resume_id` não nulo e FK composta adicional `(user_id, used_resume_version_id, used_resume_id) → resume_versions(user_id, id, resume_id)`. A referência textual conhecida pode coexistir com FKs nulas enquanto o catálogo não estiver resolvido; isso não autoriza criar versões artificiais. Valor monetário que exceda a capacidade de `bigint` exige revisão, preservando o original no item; nunca truncar ou arredondar para caber.

### job_analyses

Uma linha representa um snapshot completo de análise individual. Várias análises podem pertencer à mesma vaga, sem exigir candidatura. Snapshots importados são imutáveis; uma correção gera outro snapshot.

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| job_id | uuid | NN | FK → jobs. |
| import_item_id | uuid | NN | FK → import_items; uma análise por item aplicado. |
| ai_provider | text | NN | Enum unificado dos provedores; Muse operacional não cria análise vazia. |
| ai_model, analyzed_at_raw | text | N | Modelo e momento original; preservar precisão indefinida. |
| analyzed_at | timestamptz | N | Só preencher se o original trouxer instante com fuso inequívoco. |
| recommended_resume_external_ref | text | N | Código original do currículo recomendado. |
| recommended_resume_id, recommended_resume_version_id | uuid | N | FKs → resumes/resume_versions, sem presumir a versão atual. |
| recommended_score | smallint | N | Projeção explícita do score recomendado, `CHECK 0..100`; não calculável é `NULL`. |
| recommend_application | boolean | N | `NULL` significa recomendação desconhecida. |
| application_priority | text | N | `VERY_HIGH`, `HIGH`, `MEDIUM`, `LOW`, `VERY_LOW`. |
| details | jsonb | NN | Objeto `analysis` completo: scores por currículo, breakdown, justificativas, competências, riscos e sugestões. |

Aplicar à versão recomendada a mesma regra de FK composta e não nulidade do currículo da candidatura. `recommended_score` é extraído do score do ID recomendado, sem recalcular nem eleger um maior score implicitamente; se não houver valor disponível, manter `NULL`. O JSONB conserva o detalhamento por currículo sem fixar colunas `score_01`/`score_02`. Indicadores de resultado por currículo usam a candidatura e seu currículo efetivamente usado; consultas detalhadas de competências/scores podem expandir `details`, sem tratar metadados desconhecidos como zero. Projeções relacionais e JSONB devem ser gravados consistentemente na mesma transação.

### resumes

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| external_ref | text | N | Código lógico por usuário, como `01`; único quando preenchido. |
| label | text | NN | Nome de organização do currículo, não conteúdo pessoal neste repositório. |
| resume_type | text | N | `JAVA_BACKEND`, `ARTIFICIAL_INTELLIGENCE`, `OTHER`; desconhecido é `NULL`. |
| archived_at | timestamptz | N | Arquivamento preserva referências históricas. |

### resume_versions

Versão imutável explicitamente cadastrada; conhecer somente `usedResumeId` não identifica uma versão.

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| resume_id | uuid | NN | FK → resumes. |
| version_number | integer | NN | Positivo e único por usuário/currículo; atribuído no cadastro de versão, não na importação de código lógico. |
| content_hash | text | N | SHA-256 do conteúdo conhecido, 64 caracteres hexadecimais. |
| storage_key | text | N | Referência privada a arquivo; não URL pública nem arquivo no Git. |
| description | text | N | Identificação informada da revisão. |

Uma versão poderá ser cadastrada por identificação explícita mesmo sem arquivo; não inventar conteúdo, hash ou data de edição. `created_at` indica cadastro da versão no sistema, não a data de elaboração do currículo.

### import_batches

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| contract_type | text | NN | `CHATGPT_INDIVIDUAL`, `MUSE_OPERATIONAL`, `LEGACY` ou `UNKNOWN`; este último indica formato não identificado e bloqueia importação automática. Os demais exigem adaptador explícito. |
| schema_version | text | N | Versão declarada; ausente no legado fica `NULL` e requer revisão. |
| external_batch_id | text | N | `batchId` Muse; não é ID interno nem chave suficiente de idempotência. |
| file_sha256 | text | NN | SHA-256 dos bytes recebidos, 64 caracteres hexadecimais. |
| source_filename | text | N | Nome sanitizado para exibição, não usado para detectar formato. |
| exported_at | timestamptz | N | Instante Muse quando válido; ausente no ChatGPT. |
| envelope | jsonb | N | Metadados externos sem o array de itens; pode ser nulo se o JSON não for legível. |
| raw_storage_key | text | N | Arquivo bruto privado para diagnóstico, inclusive JSON inválido; nunca no Git/log. |
| envelope_valid | boolean | N | Resultado estrutural somente do envelope, independente da validade dos itens; `NULL` enquanto não validado ou formato não identificado. |
| status | text | NN | `RECEIVED`, `INVALID`, `REVIEW`, `PROCESSING`, `COMPLETED`, `PARTIAL`. |
| validation_errors | jsonb | NN | Array de códigos/caminhos, inicialmente `[]`; sem cópia de valores pessoais em mensagens. |
| processed_at | timestamptz | N | Fim do processamento, não data de envio de candidatura. |

JSON ilegível ou envelope inválido torna o lote `INVALID` e impede qualquer aplicação de itens. Com envelope válido, cada registro é validado separadamente: itens inválidos ficam `INVALID`, com erros próprios em `import_items.validation_errors`, enquanto os válidos podem ser importados; o lote termina `PARTIAL` se houver importação e itens não importados. `contract_type = UNKNOWN` mantém o lote em `REVIEW`, sem efeitos de domínio ou importação automática; uma identificação explícita e nova validação são necessárias antes de processá-lo.

### import_items

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| batch_id | uuid | NN | FK → import_batches. |
| item_number | integer | NN | Posição positiva; individual ChatGPT usa 1; única por lote. |
| payload | jsonb | NN | Registro original; não sobrescrever ao revisar. |
| normalized_payload | jsonb | N | Proposta de adaptação/revisão separada do original. |
| effect_key | text | NN | SHA-256 de tipo/versão + JSON canônico do registro original; escopo de efeito por usuário. |
| simulated | boolean | N | Valor de origem; ausência no legado é desconhecida, não `false` implícito. |
| declared_status | text | N | Estado externo, sem confundir com estado do processamento. |
| status | text | NN | `PENDING`, `INVALID`, `REVIEW`, `IMPORTED`, `DUPLICATE`, `SIMULATED`, `FAILED`. |
| validation_errors, review_reasons | jsonb | NN | Arrays de códigos/caminhos, inicialmente `[]`. |
| resolution | jsonb | N | Decisão manual, responsável autenticado e justificativa; não muda o payload bruto. |
| job_id, application_id | uuid | N | FKs → jobs/applications, preenchidas somente quando associados com segurança. |
| duplicate_of_item_id | uuid | N | FK autorreferente → item anterior cujo efeito já foi aplicado. |
| processed_at | timestamptz | N | Instante de processamento do item. |

`effect_key` não representa a identidade da vaga. `IMPORTED` é terminal: chave e resultado aplicado permanecem imutáveis para não liberar a proteção contra repetição. Revisão autorizada de item ainda não aplicado mantém a chave original e registra a decisão; correção de item já aplicado requer novo item/payload e revisão se houver conflito. Erros de sintaxe do arquivo ficam no lote, sem fabricar um item JSON. A FK composta adicional `(user_id, application_id, job_id) → applications(user_id, id, job_id)` e `CHECK (application_id IS NULL OR job_id IS NOT NULL)` impedem associar candidatura de outra vaga.

### application_history

Eventos imutáveis; criar um evento inicial ao materializar a candidatura. Alterações posteriores preservam antes/depois, motivo e proveniência.

| Campo além dos comuns | Tipo | Nulo | Regra |
| --- | --- | --- | --- |
| application_id | uuid | NN | FK → applications. |
| event_type | text | NN | `CREATED`, `STATUS_CHANGED`, `DATA_UPDATED`, `CORRECTED`. |
| from_status | text | N | Estado anterior; `NULL` somente no evento inicial. |
| to_status | text | NN | Estado resultante dentre os oito estados da candidatura. |
| effective_on | date | N | Data do fato, quando conhecida; não derivar do instante de importação. |
| recorded_by | text | NN | `USER` ou `IMPORT`; autor da alteração no sistema, distinto de quem enviou a candidatura. |
| import_item_id | uuid | N | FK → import_items; obrigatório para evento de importação. |
| changes | jsonb | NN | Diferenças antes/depois e razão, com origem por campo. |

`created_at` é o instante de registro do evento. `CHECK` exige `from_status IS NULL` no evento `CREATED`, estado anterior presente nos demais e `import_item_id` presente se `recorded_by = 'IMPORT'`. Retentativa sem alteração não gera novo evento.

## Chaves, unicidade e índices

Além das PKs e `UNIQUE (user_id, id)` comuns, prever os seguintes índices B-tree, salvo indicação diferente. Nenhuma identidade é global entre usuários.

| Tabela | Unicidade e índices adicionais |
| --- | --- |
| users | `UNIQUE (auth_subject)`. |
| jobs | `UNIQUE (user_id, source_platform, external_id)` parcial quando origem não é `UNKNOWN` e ID não é nulo; `UNIQUE (user_id, source_platform, canonical_url)` parcial quando origem conhecida e URL não nula; índice `(user_id, created_at, id)` e `(user_id, work_model, seniority)`. |
| applications | `UNIQUE (user_id, job_id)` e `UNIQUE (user_id, id, job_id)` para a FK do item; índices `(user_id, status, applied_on)`, `(user_id, application_platform, applied_on)` e `(user_id, used_resume_id, applied_on)`; índice `(user_id, used_resume_version_id)`. Não tornar ID externo de candidatura único até definir seu escopo por plataforma. |
| job_analyses | `UNIQUE (user_id, import_item_id)`; índices `(user_id, job_id, created_at, id)`, `(user_id, application_priority, recommended_score)`, `(user_id, recommended_resume_id)`, `(user_id, recommended_resume_version_id)`; GIN `details jsonb_path_ops` para contenção de competências/riscos se essas consultas forem usadas. |
| resumes | `UNIQUE (user_id, external_ref)` parcial quando não nulo. |
| resume_versions | `UNIQUE (user_id, resume_id, version_number)`, `UNIQUE (user_id, id, resume_id)` para vincular versão e currículo; índice `(user_id, resume_id, content_hash)` não único para consulta, sem presumir que hash identifique a versão lógica. |
| import_batches | `UNIQUE (user_id, file_sha256)`; índices `(user_id, contract_type, external_batch_id)` e `(user_id, status, created_at)`. O ID externo do lote não é único: versões conflitantes precisam ser preservadas para revisão. |
| import_items | `UNIQUE (user_id, batch_id, item_number)`; `UNIQUE (user_id, effect_key)` parcial somente em `status = 'IMPORTED'`; índices `(user_id, batch_id, status)`, `(user_id, effect_key)`, `(user_id, job_id)`, `(user_id, application_id)`, `(user_id, duplicate_of_item_id)`. |
| application_history | Índice `(user_id, application_id, created_at, id)` e `(user_id, import_item_id)`; `UNIQUE (user_id, application_id, import_item_id)` parcial quando item não nulo, com um evento consolidado por aplicação do item. |

FKs não ganham índice automaticamente no PostgreSQL. As colunas de referência estão cobertas pelos prefixos dos índices acima; consultas de JSONB sem predicado de contenção exigirão avaliar outro índice, não indexar todo payload indiscriminadamente.

### Limites de identidade implementados

| Campo | Limite em bytes UTF-8 |
| --- | --- |
| `jobs.external_id` | 255 |
| `jobs.canonical_url` | 2048 |
| `resumes.external_ref` | 128 |
| `applications.used_resume_external_ref` | 128, mesma referência lógica de currículo |
| `job_analyses.recommended_resume_external_ref` | 128, mesma referência lógica de currículo |

As colunas continuam `text`, com `CHECK` usando `octet_length(convert_to(campo, 'UTF8'))` e rejeição de identidades vazias. Não usar `varchar(n)`, que mede caracteres, como substituto desses limites; não truncar ou cortar valores para caber. Violações retornam erro de integridade no PostgreSQL e deverão ser encaminhadas à revisão pelo importador futuro. Os testes cobrem valores ASCII e multibyte exatamente no limite e acima dele. Canonicalização e resolução de conflitos não são executadas pelas entidades ou repositórios.

Os repositórios exigem proprietário nas leituras e não expõem `findById`, `findAll` ou exclusões globais. UUIDs relacionam módulos sem carregar entidades de outro módulo; FKs compostas garantem proprietário comum e vínculo entre versão e currículo. Versões, análises e histórico usam mapeamento JPA imutável; agregados mutáveis usam `@Version`. Isso não substitui autenticação nem RLS. A persistência está pronta, mas serviços de histórico/importação ainda não estão implementados.

### Garantias adicionais de V6–V9

- `file_sha256` e `effect_key` aceitam exatamente 64 caracteres hexadecimais minúsculos. A recepção calcula SHA-256 dos bytes originais e de registros canonicalizados com formato/versão, conforme a convenção `TALLYJOB_CANONICAL_V1` no guia de validação. Números mantêm precisão arbitrária e arrays mantêm a ordem.
- Um mesmo arquivo por usuário é rejeitado pela chave única do lote. Um efeito só pode ser reivindicado por um item `IMPORTED` por usuário, inclusive sob concorrência. Outras tentativas podem coexistir; uma duplicata deve apontar para item já importado, com mesmo proprietário e hash, sem autorreferência. O estado `IMPORTED` é terminal: updates e deletes são bloqueados no banco, preservando sua chave de idempotência.
- Triggers bloqueiam alterações de identidade, hash, payload e metadados de origem do lote/item. Tipo/versão identificados do lote e resultados de validação podem evoluir explicitamente; propostas de normalização e decisões de revisão ficam separadas. Corrigir fatos de origem imutáveis, inclusive `simulated` e `declared_status`, exige um novo item corrigido. JSONB preserva o valor JSON, não sua formatação ou ordem de chaves; `raw_storage_key` referencia os bytes originais no armazenamento local privado. Valores impossíveis de representar em JSONB ficam em revisão somente com arquivo bruto, sem payload substituto fictício.
- Lotes `UNKNOWN` ou com envelope não validado não admitem novos itens `IMPORTED`. A recepção classifica erros e valida itens separadamente, mas não aplica efeitos ou marca itens novos como importados. `PARTIAL` na recepção indica resultados de validação mistos; os itens válidos ficam pendentes. Simulações ficam segregadas, e a resolução de revisões e a transação de efeitos continuam futuras.
- Além das FKs da modelagem, `(user_id, import_item_id, job_id)` em análises referencia a mesma vaga do item; `(user_id, import_item_id, application_id)` no histórico referencia a mesma candidatura do item. As chaves únicas auxiliares em itens suportam essas referências. Uma correção que mude essas identidades exige outro item/snapshot.
- Snapshots e histórico não aceitam `UPDATE` ou `DELETE`, inclusive por SQL normal. Correções são novos registros; não há timestamps ou scores de fatos preenchidos por padrão. Campos opcionais ficam nulos e `created_at` representa apenas persistência. A aplicação de cada item pode gerar um único evento consolidado por candidatura.

## Cardinalidades

O diagrama mostra relações principais; FKs de proprietário e regras compostas são as descritas acima. Cada FK N representa associação opcional; `job_analyses.import_item_id` é obrigatório e único, enquanto um item pode não gerar análise.

```mermaid
erDiagram
    users ||--o{ jobs : owns
    users ||--o{ applications : owns
    users ||--o{ job_analyses : owns
    users ||--o{ resumes : owns
    users ||--o{ resume_versions : owns
    users ||--o{ import_batches : owns
    users ||--o{ import_items : owns
    users ||--o{ application_history : owns
    jobs ||--o| applications : has_real_application
    jobs ||--o{ job_analyses : has_snapshots
    resumes ||--o{ resume_versions : has_versions
    resumes o|--o{ applications : used_resume
    resume_versions o|--o{ applications : used_version
    resumes o|--o{ job_analyses : recommended_resume
    resume_versions o|--o{ job_analyses : recommended_version
    import_batches ||--o{ import_items : contains
    import_items ||--o| job_analyses : produces
    jobs o|--o{ import_items : resolves_to
    applications o|--o{ import_items : resolves_to
    import_items o|--o{ import_items : duplicate_of
    applications ||--|{ application_history : records
    import_items o|--o{ application_history : originates
```

Lote inválido pode ter zero itens. Cada candidatura tem ao menos um evento por regra transacional do serviço; uma FK sozinha não impõe esse mínimo.

## Identidade, importação e atualizações

1. **Vaga:** buscar por usuário + plataforma conhecida + ID nativo. Sem ID, tentar URL canônica na mesma plataforma. A canonicalização preserva parâmetros identificadores e remove apenas rastreamento reconhecido. Se ID e URL apontarem para vagas diferentes, ou IDs distintos compartilharem URL, manter o item em revisão: a unicidade é uma barreira, não autorização de fusão. Origem desconhecida, identidade insuficiente ou URL sem regra segura exige revisão. Empresa/cargo parecidos nunca bastam.
2. **Concorrência:** usar transação e as chaves únicas; ao ocorrer colisão, reler os registros e verificar identidade. Nunca fazer `upsert` cego que substitua dados. Uma vaga pode ganhar ID depois de reconhecida por URL, desde que sem conflito e com proveniência.
3. **Lote repetido:** mesmos bytes e usuário retornam o lote existente; retomar apenas itens elegíveis, sem novo efeito. Mesmo `external_batch_id` com outro arquivo deve entrar em revisão antes de aplicar alterações. Semântica dos itens continua protegida mesmo em lotes com IDs distintos.
4. **Item repetido:** a convenção `TALLYJOB_CANONICAL_V1` ordena chaves e normaliza números exatos, preservando ordem de arrays e distinções entre ausente, `null`, `false` e zero. A chave inclui formato e versão. Item já `IMPORTED` gera `DUPLICATE` com referência ao anterior; repetição ainda não aplicada gera revisão. A recepção serializa por usuário, e a chave única parcial continuará protegendo a transação dos efeitos no processador futuro.
5. **Conteúdo alterado:** nova chave não implica nova vaga ou novo envio. Resolver a identidade e atualizar a mesma candidatura; preservar análises como snapshots. Se não houver mudança efetiva, associar o item e concluir sem evento adicional. Mudanças só em estado não criam análise duplicada quando análise e metadados já coincidem com snapshot da mesma vaga e origem: comparar conteúdo canônico antes de criar.
6. **Dados existentes:** valores ausentes, `null`, `UNKNOWN`, listas vazias ou padrões não apagam dados conhecidos. Correções manuais têm precedência; conflitos entre fontes conhecidas, tentativa de apagar dados e regressão de estado vão para revisão. Não assumir que o arquivo mais recentemente importado descreve o fato mais recente. Payloads e histórico preservam o que foi recebido; correções deliberadas são auditadas.
7. **Confirmação:** schema válido é necessário, não suficiente. Muse aceita booleano `false` no schema, mas esse registro requer revisão. Contradições de evidência, currículo declarado, autoria ou data não serão resolvidas inventando valores. Autoria ausente no ChatGPT permanece `NULL`; a IA auxiliadora não é presumida como remetente.
8. **Currículo e data:** `01`/`02` identificam currículo lógico por usuário, não versão. Não anexar a versão mais recente automaticamente. `appliedAt` vira `applied_on date`, inclusive quando desconhecido (`NULL`); importação e cadastro usam seus próprios timestamps. Scores ausentes permanecem nulos, sem análise fictícia para o Muse.
9. **Simulação e legado:** `simulated: true` termina como `SIMULATED` sem efeitos nas tabelas de produção; `simulated` ausente fica em revisão. Uma futura candidatura real exige registro confirmado separado, sem promover automaticamente a simulação. Legado passa por adaptador identificado e revisão de campos ausentes; não relaxar os contratos nem falsificar obrigatórios.

## Estados e indicadores

`applications.status` aceita exclusivamente **APPLIED, SCREENING, ASSESSMENT, INTERVIEW, OFFER, HIRED, REJECTED, WITHDRAWN**. Novas candidaturas confirmadas iniciam em `APPLIED`; avanços, rejeição ou retirada exigem ação explícita e geram histórico. Etapas podem ser puladas; não inventar eventos intermediários. Correções de regressão/reabertura exigem revisão e motivo, preservando o histórico. Reimportar `APPLIED` não regride uma candidatura em `INTERVIEW` ou encerrada.

`ANALYZED` e `SKIPPED` são estados externos de análise/decisão da vaga: podem gerar `jobs.disposition = SAVED/SKIPPED` e snapshot de análise, mas não linha de candidatura nem evento de envio. Não substituir um processo existente por um descarte importado sem revisão.

Contar candidaturas pela linha única de `applications`, nunca por lotes, itens, snapshots ou eventos. Separar métricas de origem (`jobs.source_platform`), candidatura (`application_platform`), assistência (`assisted_ai_provider`) e autoria (`application_actor`, com grupo desconhecido). Agrupar por currículo usado; versão desconhecida permanece categoria desconhecida. Simulações e itens pendentes/rejeitados não entram nos indicadores reais. Datas nulas ficam sem período conhecido, sem usar data da importação como substituta. Evitar multiplicação de contagens em joins com análises ou histórico.

## Próximas etapas de persistência

Implementar os serviços de aplicação dos registros ao domínio/histórico. Definir canonicalização de URLs, armazenamento distribuído, retenção/reconciliação dos arquivos locais, exclusão por usuário, autenticação e gestão do catálogo de currículos. Evoluir confirmação operacional, reconciliação de datas e seleção de snapshot para leitura. A recepção já possui limites operacionais, hashes e validação, sem alterar V1–V9; unidade monetária e precisão de `analyzedAt` ainda não formalizadas não são inventadas.
