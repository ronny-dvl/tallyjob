# Contratos de importação

Esta pasta reúne os formatos de entrada previstos para o Tallyjob. **A importação, os adaptadores e o modelo interno ainda não estão implementados.** As regras abaixo são propostas para orientar o backend futuro; não alteram os contratos originais.

## Arquivos e diferenças

| Aspecto | ChatGPT | Muse |
| --- | --- | --- |
| Arquivo | [tallyjob-template-v1.json](tallyjob-template-v1.json), validado por [tallyjob-chatgpt-schema-v1.json](tallyjob-chatgpt-schema-v1.json) | [tallyjob-muse-contract-v1.json](tallyjob-muse-contract-v1.json) |
| Natureza | Template JSON de um registro individual de análise, acompanhado por um JSON Schema Draft 2020-12. | JSON Schema declarado como draft 2020-12; descreve o formato de um lote, não contém um lote de candidaturas. |
| Organização | Blocos `metadata`, `job`, `analysis` e `application`. | Envelope com `schemaVersion`, `recordType`, `batchId`, `exportedAt` e array `applications` com ao menos um item. |
| Finalidade | Compatibilidade curricular, recomendação de currículo, competências e informações da candidatura. | Registro operacional de candidaturas enviadas; a descrição exclui rascunhos, falhas e vagas descartadas. |
| Origem e IA | `job.source` e `job.applicationPlatform` começam como `UNKNOWN`; `metadata.aiProvider` é `OPENAI`. | `source` e `applicationPlatform` são fixados em `INDEED`; `aiProvider` é fixado em `MUSE`. |
| Análise | Prevê `resumeScores`, justificativas, recomendação e lacunas, inicialmente sem resultados. | Não contém scores ou análise curricular aprofundada. |
| Envio | `application.status` começa como `ANALYZED`; não há campo de autoria do envio. | `status` é `APPLIED`; `applicationActor` exige `MUSE` ou `USER`. |
| Simulação e confirmação | `confirmedByUser` e `simulated` começam como `false`. | `simulated` deve ser `false`; `confirmedByUser` é booleano e `confirmationEvidence` é obrigatório. |

O template individual contém valores iniciais; o novo schema ChatGPT formaliza sua validação estrutural. Seus valores padrão não comprovam análise concluída ou candidatura enviada. O schema Muse restringe propriedades adicionais tanto no envelope quanto em cada candidatura. O template e o contrato Muse permanecem em sua forma original.

## Schema individual do ChatGPT v1

O [schema ChatGPT](tallyjob-chatgpt-schema-v1.json) formaliza o contrato `1.0` sem alterar o template existente. A aplicação e a importação continuam não implementadas. O protocolo de referência não é distribuído neste repositório.

### Presença, tipos e valores

- Todos os quatro blocos e todas as chaves do template são obrigatórios, incluindo as chaves dos objetos internos. Não há chaves opcionais nesta exportação completa: informação indisponível usa `null` nos campos que o permitem e listas sem elementos usam `[]`. Presença obrigatória não significa valor necessariamente conhecido.
- Objetos não aceitam propriedades adicionais, conforme o conjunto exato de chaves do contrato. Arquivos legados incompletos precisam de adaptação explícita antes dessa validação; o schema não injeta padrões nem converte tipos.
- Plataformas, provedores de IA, modalidades, senioridades, prioridades e demais enums seguem os valores padronizados do contrato. `schemaVersion` é sempre `"1.0"`. Não há limite rígido de caracteres derivado de recomendações preferenciais de concisão.
- `resumeScores` contém uma entrada de cada currículo: `01` / `JAVA_BACKEND` e `02` / `ARTIFICIAL_INTELLIGENCE`, em qualquer ordem. `score` é inteiro de 0 a 100 ou `null` se não calculável. Os componentes do breakdown aceitam números de 0 a 100 ou `null`; não são limitados a 60/25/15 porque pesos de categorias sem critérios podem ser redistribuídos.
- `skills` descreve competências do currículo recomendado, com nome, tipo (`REQUIRED`, `PREFERRED`, `RELATED`), estado (`MATCHED`, `PARTIAL`, `NOT_DEMONSTRATED`), grupo composto e evidência. `NOT_APPLICABLE` é um fator de cálculo, não um estado exportável de competência.
- `risks` contém descrição e severidade (`HIGH`, `MEDIUM`, `LOW`). Sugestões curriculares contêm seção, texto atual, texto sugerido, motivo e `requiresConfirmation` booleano; textos indisponíveis podem ser `null`. A necessidade real de confirmação exige revisão da evidência, não pode ser inferida pelo schema.

### Status, confirmação e simulação

| Status | `usedResumeId` | `appliedAt` | `confirmedByUser` |
| --- | --- | --- | --- |
| `ANALYZED` | `null` | `null` | `false` |
| `SKIPPED` | `null` | `null` | `false` |
| `APPLIED` | `"01"` ou `"02"`, efetivamente utilizado | Data `YYYY-MM-DD` conhecida ou `null` | `true` |

O currículo utilizado não precisa ser o recomendado. `simulated` é um booleano obrigatório, sem valor padrão implícito: `true` identifica uma simulação e `false` um registro declarado real. As mesmas regras estruturais de status se aplicam às simulações; um `APPLIED` simulado não comprova envio real. Nenhum status ou booleano substitui confirmação explícita do usuário ou autoriza a IA a enviar candidaturas. A autoria do envio continua ausente deste formato.

### Limites deliberados e validação de negócio

`job.salary` aceita qualquer valor JSON, inclusive `null`: o contrato não define seu tipo ou estrutura, moeda ou periodicidade. `employmentType` e `workSchedule` aceitam texto ou `null`, sem enums fechados. `metadata.analyzedAt` aceita texto ou `null`, sem impor uma precisão de horário ainda ambígua. Essas permissões preservam os dados originais e não tornam seus formatos interoperáveis automaticamente.

`postedAt` e `appliedAt` usam `format: date`; URLs usam `format: uri`. O validador deve habilitar a verificação de formatos. Uma URI válida não significa endereço acessível, origem verificada ou candidatura realizada.

Permanecem fora da validação estrutural: evidências verdadeiras, consentimento, exclusão de logística do score, cálculo e redistribuição dos pesos 60/25/15, arredondamento do total, até duas casas decimais no breakdown, coerência da soma, justificativas, prioridade ajustada por impedimentos, ausência de competências duplicadas e confirmação de sugestões dependentes de conhecimento não demonstrado. Nenhuma pontuação fictícia é criada para preencher ausências.

### Verificação reproduzível

Requer Python e as dependências declaradas em [requirements-dev.txt](requirements-dev.txt), incluindo `jsonschema` com o extra `format-nongpl` para a verificação de formatos. Instale-as no ambiente de validação escolhido:

```sh
python -m pip install -r contracts/requirements-dev.txt
python -m unittest discover -s contracts/tests -p "test_*.py" -v
```

Execute a partir da raiz do repositório. A suíte em [tests/test_chatgpt_schema.py](tests/test_chatgpt_schema.py) verifica o metaschema Draft 2020-12, usa `FormatChecker` e exige os verificadores de data e URI disponíveis. Valida o template original e exemplos sintéticos, incluindo todos os status reais/simulados, limites de score, pesos redistribuídos, competências, riscos, sugestões, obrigatoriedade das chaves e rejeição de tipos, enums, datas e URLs inválidos. Os exemplos são gerados em memória; nenhum currículo ou candidatura real é necessário.

## Modelo interno unificado proposto

Cada formato deverá ter um adaptador que normalize os registros para um modelo interno comum, mantendo a proveniência e a versão do formato. Um lote Muse produzirá registros individuais relacionados ao lote; o template ChatGPT produzirá um registro individual com análise opcional.

O modelo deverá separar vaga, candidatura e análise. Importar uma análise não significa registrar um envio. Receber uma candidatura operacional não significa que houve avaliação curricular. Esses conceitos deverão ser associados apenas quando houver identidade suficiente e evidências compatíveis.

### Identificação e responsabilidade

| Conceito interno | Template ChatGPT | Schema Muse | Regra proposta |
| --- | --- | --- | --- |
| Plataforma de origem da vaga | `job.source` | `applications[].source` | Indica onde a vaga foi encontrada. |
| Plataforma de candidatura | `job.applicationPlatform` | `applications[].applicationPlatform` | Indica onde a candidatura ocorreu; pode ser diferente da origem no modelo interno. |
| IA que auxiliou | `metadata.aiProvider` e `metadata.aiModel` | `applications[].aiProvider` | Registra a assistência de IA declarada; não identifica quem enviou. |
| Responsável pelo envio | Ausente | `applications[].applicationActor` | Usar somente a autoria explicitamente registrada. Ausência deverá permanecer desconhecida. |

O nome do arquivo, o importador, a plataforma de origem, o provedor de IA e a confirmação do usuário **não comprovam autoria do envio**. No contrato Muse atual, os valores fixos restringem o formato ao Indeed; ampliar plataformas exigirá uma decisão de versionamento, sem relaxar silenciosamente o schema.

### Identidade e deduplicação

- Usar como identificação primária da vaga a combinação de plataforma de origem normalizada e ID nativo (`job.externalId` ou `applications[].externalId`), quando ambos forem conhecidos e válidos. IDs iguais de plataformas diferentes não identificam a mesma vaga automaticamente.
- Usar a URL canônica da vaga (`job.jobUrl` ou `applications[].jobUrl`) como alternativa quando o ID nativo não estiver disponível. A canonicalização deverá seguir regras por plataforma, preservando parâmetros que identificam a vaga e removendo apenas rastreamento reconhecido.
- Não usar `applicationUrl` como substituto automático de `jobUrl`. O ID da candidatura (`externalApplicationId`, disponível no template ChatGPT) também não deve ser confundido com o ID da vaga.
- Encaminhar registros sem identificação suficiente, URLs conflitantes ou correspondências ambíguas para revisão manual. Não fundir registros por aproximação de título ou localização. **Empresas iguais não tornam vagas duplicadas.**
- Separar a deduplicação da vaga da identificação do envio: uma vaga pode ter histórico de candidaturas, análises e tentativas distintas. A política para distinguir novos envios de atualizações ainda precisa ser definida.

### Reimportação e atualizações

- A reimportação do mesmo registro deverá ser idempotente: não duplicar a vaga, a candidatura ou seus eventos já reconhecidos. `batchId` deverá ajudar a rastrear o lote; não será a única chave de deduplicação, pois um registro pode reaparecer em outro lote.
- Preservar dados existentes ao receber campos ausentes, `null`, `UNKNOWN`, listas vazias ou valores padrão sem evidência de alteração. Esses valores não deverão apagar informações conhecidas nem representar exclusão automaticamente.
- Não substituir silenciosamente correções manuais, análises existentes ou dados de envio por valores conflitantes de outra fonte. Preservar a proveniência das informações e encaminhar conflitos sem precedência definida para revisão.
- Uma importação operacional sem análise deverá manter uma análise anterior válida. Importar uma análise não deverá regredir automaticamente o estado de uma candidatura já enviada.
- Definir antes da implementação as regras de precedência, atualização de listas, exclusão explícita e tratamento de correções do mesmo lote. A política de falhas parciais de lote também permanece em aberto.

### Análise ausente, legado e simulações

- Representar ausência de análise como **desconhecida** no modelo interno, sem inventar scores, notas zero, justificativas ou recomendações. A ausência desses campos no Muse não equivale a incompatibilidade curricular.
- Preservar `null`, `false`, zero e campo ausente como conceitos distintos. Por exemplo, `recommendApplication: null` não significa recomendação negativa, e `confirmedByUser: false` não comprova falha no envio.
- Prever compatibilidade com arquivos legados por adaptadores explícitos, mantendo os valores originais e registrando campos desconhecidos. Detectar formatos pela versão e estrutura, sem depender apenas do nome do arquivo. Versões não reconhecidas ou estruturas ambíguas deverão exigir revisão, sem conversão silenciosa.
- A falta de `applicationActor` em um arquivo legado deverá resultar em autoria desconhecida. Como o schema Muse atual exige `MUSE` ou `USER`, um arquivo sem essa informação não pode ser declarado válido nesse schema nem receber um ator inventado; deverá seguir uma rota de legado identificada ou revisão.
- Distinguir candidaturas reais e simuladas no modelo, no histórico e nos indicadores. O Muse atual aceita somente `simulated: false`; arquivos simulados não se enquadram nesse schema. No template ChatGPT, o valor inicial `false` não é evidência de envio real, especialmente com estado `ANALYZED`.
- Quando a natureza real ou simulada estiver ausente no legado, mantê-la desconhecida até confirmação. Uma simulação não deverá ser promovida a candidatura real nem sobrescrevê-la automaticamente ao compartilhar a mesma vaga.

## Ambiguidades a resolver antes do backend

| Tema | Limite atual e decisão necessária |
| --- | --- |
| Confirmação do resultado | A descrição Muse fala em candidaturas reais confirmadas e define `confirmedByUser` como confirmação explícita do resultado, mas o schema admite `false`. Definir a regra de aceitação e o papel de `confirmationEvidence`, sem confundir autorização com confirmação. |
| Autoria desconhecida | `applicationActor` no Muse não permite `null` ou `UNKNOWN`; o template ChatGPT não possui esse campo. Definir a representação interna e o tratamento de legado sem alterar ou violar o schema Muse atual. |
| Datas | `appliedAt` no Muse é uma data ou `null`, enquanto `exportedAt` é `date-time`; `metadata.analyzedAt` no template não tem formato formalizado. Definir precisão, fuso e validação sem inventar horário de envio. |
| Identificadores e URLs | Muse permite `externalId` e `jobUrl` nulos simultaneamente e não exige unicidade de itens ou IDs. Definir normalização, canonicalização, identidade da candidatura e tratamento de lotes repetidos ou corrigidos. |
| Currículos | Os IDs `01` e `02` aparecem nos dois formatos; Muse limita `usedResumeId` a esses valores. Definir catálogo, escopo e versionamento dos currículos antes de assumir equivalência entre arquivos. |
| Scores e remuneração | O schema ChatGPT formaliza scores totais de 0 a 100; cálculo, evidências e arredondamento exigem validação de negócio. `job.salary` permanece sem tipo fechado. Muse traz `salaryExpectation` como inteiro não negativo e moeda `BRL`, sem unidade monetária ou periodicidade explícitas. Não confundir pretensão salarial com salário da vaga. |
| Versões e legado | Ambos usam versão `1.0`, em posições e formatos diferentes. Definir identificação do formato, versões de legado suportadas e evolução sem aceitar qualquer estrutura como compatível. |
| Validação operacional | O template ChatGPT agora tem schema próprio; ambos os schemas validam estrutura, mas não garantem evidência verdadeira. Definir validação de negócio e habilitar verificação de formatos de data/URI além da sintaxe JSON. |

## Validação e privacidade

A sintaxe JSON deverá ser validada no template e nos schemas. Registros individuais deverão ser validados contra o schema ChatGPT; futuros lotes, contra o schema Muse, com verificação explícita de formatos e regras de negócio. A simples leitura do JSON não valida candidaturas nem resolve as ambiguidades acima.

Este diretório deve conter apenas contratos e documentação. Candidaturas reais, currículos, evidências pessoais e credenciais não devem ser publicados no repositório. Qualquer exemplo futuro deverá utilizar dados sintéticos identificados como tal.
