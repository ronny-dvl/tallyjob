# Recepção e validação JSON

Implementadas como serviço interno em `com.tallyjob.imports.JsonImportReceptionService`. A chamada `receive(userId, sourceFilename, inputStream)` exige usuário existente e retorna ID do lote, formato, estado, indicação de arquivo repetido e quantidade de itens. O chamador conserva a responsabilidade de fechar o stream. Não há controller, autenticação ou criação de vagas, candidaturas, análises ou histórico nesta etapa.

## Contratos e validação

O build Maven empacota os schemas e o template diretamente de `contracts/`, sem cópias manuais ou alteração dos arquivos originais. O NetworkNT `json-schema-validator` **1.5.9** executa Draft 2020-12 com `formatAssertionsEnabled(true)`, incluindo validação de datas e URIs. Cada validação registra o primeiro erro com código e caminho; mensagens que contêm valores do arquivo não são persistidas como diagnóstico.

O formato é identificado pela estrutura e versão `1.0`, nunca pelo nome do arquivo. Estruturas ambíguas, versões não suportadas e formatos desconhecidos resultam em `UNKNOWN`/`REVIEW`, sem itens aceitos automaticamente. `LEGACY` continua previsto na persistência, mas nenhum adaptador legado foi implementado.

No Muse, o schema de envelope é derivado em memória do contrato original substituindo somente o schema de `applications.items` por `true`. Permanecem as regras do envelope, inclusive campos obrigatórios, propriedades extras, tipo do array e quantidade mínima. Cada elemento é depois validado contra o schema original de item. Envelope inválido bloqueia todos os itens; registro inválido recebe `INVALID` individualmente sem bloquear os demais registros válidos.

O ChatGPT é um lote interno de um registro: formato/versão reconhecidos constituem o envelope interno, e o registro completo é validado contra seu schema. Assim, um registro ChatGPT inválido pode ter `envelope_valid = true` e um item `INVALID`; não se trata de um envelope Muse.

## Limites e preservação

| Limite | Comportamento |
| --- | --- |
| Arquivo: 5 MiB (5 × 1024 × 1024 bytes) | Leitura limitada; exceder rejeita a chamada sem aceitar, arquivar ou persistir um prefixo incompleto. O chamador mantém o arquivo original. |
| Lote Muse: 500 registros | Acima do limite, nenhum subconjunto é persistido como itens; o arquivo completo aceito pelo limite de bytes permanece arquivado, com erro `ITEM_LIMIT`. |
| ID externo do lote: 255 bytes UTF-8 | Exceder gera revisão, preserva o valor no envelope e nos bytes originais e deixa a projeção indexada `external_batch_id` nula; não corta o ID. |
| Profundidade: 128 níveis | Exceder impede parsing e registra lote inválido, preservando os bytes aceitos. |
| Token numérico: 100.000 caracteres | Limite adicional de recursos do parser; exceder registra lote inválido sem arredondamento ou corte do valor original arquivado. |
| Chaves duplicadas e documentos adicionais | Rejeitados em qualquer nível; não prevalece silenciosamente a última chave ou o primeiro documento. |

O parser usa `BigInteger` e `BigDecimal`, sem conversão intermediária para `double`. O mapeador JSON do Hibernate também mantém essa precisão ao gravar e reler JSONB. Valores impossíveis de representar em JSONB — NUL, surrogates isolados ou números fora do intervalo de `numeric` do PostgreSQL — geram revisão com arquivo original preservado e sem itens/projeções JSONB inventados. Isso não é uma aceitação automática desses registros.

Arquivos dentro do limite de bytes, inclusive os inválidos, são preservados integralmente em armazenamento local, referenciado por `raw_storage_key`. JSONB conserva o valor JSON; os bytes arquivados preservam formatação, ordem original das chaves e representação textual dos números. Nenhum valor de data ou score desconhecido é preenchido.

## Hashes e canonicalização v1

- `file_sha256`: SHA-256 de todos os bytes originais, em hexadecimal minúsculo.
- `effect_key`: SHA-256 do UTF-8 da representação canônica do array `["TALLYJOB_CANONICAL_V1", formato, versão, registro]`. A versão ausente, quando usada pelo utilitário, é `null`, diferente da string `"null"`.
- Objetos têm chaves ordenadas pela comparação ordinal UTF-16 do Java; arrays mantêm sua ordem. Strings são escapadas como JSON, sem normalização Unicode. Ausência, `null`, booleanos e números permanecem distintos.
- Números usam valor decimal arbitrário exato, `stripTrailingZeros().toString()`; zeros numéricos usam `0`. Por isso `1`, `1.0` e `1e0` têm a mesma identidade matemática, sem colapsar números grandes ou frações distintas. Esta convenção própria não é RFC 8785, que não é adotada por causa das necessidades de precisão arbitrária.

A versão de canonicalização integra o hash; uma mudança futura exige outra convenção explícita, sem recalcular chaves históricas silenciosamente. Canonicalização JSON não canonicaliza URLs nem identifica vagas.

## Transação, concorrência e estados

A recepção possui transação própria (`REQUIRES_NEW`) e exige um usuário previamente persistido. Um lock transacional consultivo PostgreSQL por usuário serializa recepções desse proprietário, inclusive entre processos, antes das verificações de hashes e IDs externos. As constraints de unicidade existentes permanecem como proteção adicional. Usuários diferentes conservam namespaces independentes.

Mesmos bytes e usuário retornam o lote já existente, sem novas linhas. Mesmo ID externo de lote com outro arquivo cria um novo lote em revisão e preserva o anterior. Registros com efeito já `IMPORTED` são `DUPLICATE`, apontando para o item importado. Repetições de registros ainda não aplicados ficam em revisão (`REPEATED_RECORD`), sem utilizar indevidamente o estado `DUPLICATE`, cuja FK exige alvo importado.

| Resultado do registro | Estado do item nesta etapa |
| --- | --- |
| Estruturalmente válido, aguardando aplicação futura | `PENDING` |
| Violação do schema | `INVALID` |
| Simulação válida do ChatGPT | `SIMULATED` |
| Muse com `simulated: true` | `INVALID`, pois o contrato Muse exige `false` |
| Muse sem confirmação do resultado, repetição pendente ou ID de lote conflitante | `REVIEW` |
| Mesmo efeito já aplicado anteriormente | `DUPLICATE` |

Nenhuma recepção marca item novo como `IMPORTED`, atribui `job_id`/`application_id` ou gera efeitos nas tabelas de domínio. Na fase de recepção, o lote usa `RECEIVED` para registros válidos/segregados sem erros, `PARTIAL` para resultados individuais mistos, `INVALID` para bloqueios estruturais/operacionais ou todos os itens inválidos e `REVIEW` para bloqueios de revisão. `PARTIAL` aqui significa validação parcialmente elegível, não candidaturas parcialmente criadas. `processed_at` continua nulo, reservado ao processamento futuro.

## Armazenamento e limites atuais

`TALLYJOB_IMPORT_STORAGE` configura o diretório; por padrão é `.tallyjob/imports`, relativo ao diretório de execução e ignorado pelo Git. O caminho de cada arquivo usa somente UUID do usuário e hash calculado, nunca o nome fornecido. A escrita usa arquivo temporário e renomeação atômica; onde POSIX está disponível, diretórios usam permissão 0700 e arquivos 0600. No Windows, as ACLs do diretório devem ser administradas pelo operador. Nenhum arquivo é servido por HTTP.

Falha de armazenamento impede o commit da recepção. Arquivo e banco não formam uma transação distribuída: uma falha de banco após a escrita pode deixar arquivo órfão, conservado para reconciliação futura, sem limpeza automática. Deploys com múltiplas instâncias precisam de diretório persistente compartilhado. Revisão manual, retenção, aplicação dos registros ao domínio e autenticação ainda não estão implementadas.
