# 🏭 Stockflow API

API para gestão de fluxo de estoque e integração com sistemas externos.

## 🚀 Início Rápido

```bash
# Executar imediatamente (não requer configuração)
./mvnw spring-boot:run
```

🎯 **A aplicação agora inicia sem problemas!** Os erros de placeholder foram corrigidos.

## 📚 Documentação

Toda a documentação técnica está organizada na pasta [`docs/`](docs/).

- 📖 **[Índice completo](docs/README.md)** - Lista de toda documentação
- ⚡ **[Configuração rápida](docs/ENV_SETUP_FIXED.md)** - Como configurar variáveis de ambiente
- 🐳 **[Docker](docs/DOCKER_README.md)** - Execução com Docker
- 🔌 **[API Externa](docs/EXTERNAL_API_CLIENT.md)** - Configuração de integrações

## 🏗️ Tecnologias

- **Spring Boot 3.x** - Framework principal
- **PostgreSQL** - Banco de dados
- **Docker** - Containerização
- **Flyway** - Migrations
- **Swagger/OpenAPI** - Documentação da API

## 🔧 Configuração

### Desenvolvimento Local

```bash
# 1. Executar (funciona sem configuração adicional)
./mvnw spring-boot:run

# 2. Para usar API externa real, edite o .env:
EXTERNAL_API_TOKEN=seu_token_aqui
EXTERNAL_API_SECRET=seu_secret_aqui
```

### Docker

```bash
docker-compose up
```

## ⚠️ Problemas Comuns

- **❌ Could not resolve placeholder**: ✅ **Resolvido!** - App agora inicia com valores padrão
- **❌ PostgreSQL dialect warning**: ✅ **Resolvido!** - Configuração removida
- **❌ DotenvPropertySource error**: ✅ **Resolvido!** - Dependência removida

## 📍 URLs

- **API**: http://localhost:8080
- **Swagger**: http://localhost:8080/swagger-ui.html
- **Health**: http://localhost:8080/actuator/health

## 📞 Suporte

Para configurações detalhadas e troubleshooting, consulte a [documentação completa](docs/).

## Sincronização de pedidos

- A API sincroniza todos os pedidos `stock` a cada 30 minutos, enquanto o servidor estiver ativo. A primeira execução ocorre 30 minutos após a inicialização.
- O botão no app permite sincronizar imediatamente, com ou sem período de criação do pedido.
- O iApp limita as páginas a 50 registros. A API percorre todas as páginas e persiste lotes de até 150 registros, sem limitar o total de pedidos.
- Novas sincronizações atualizam os registros pelo ID externo e preservam o separador, status interno e lotes atribuídos aos itens que continuam com o mesmo produto.
- As execuções manual e automática são serializadas na mesma instância da API. Em caso de falha, os lotes já concluídos permanecem salvos e podem ser reprocessados.
- A sincronização manual e a atribuição do separador exigem `ADMIN`; somente usuários ativos com papel `PICKER` podem ser atribuídos.

Rotas abaixo são relativas ao contexto `/v1/stockflow-api`:

| Método | Rota | Uso |
|---|---|---|
| GET | `/orders` | Consultar pedidos salvos, sem chamar o iApp |
| POST | `/orders/sync` | Sincronizar com o iApp; retorna `processed`, `created`, `updated` |

Ambas aceitam `startDate` e `endDate` opcionais em `AAAA-MM-DD`. Informe as duas ou nenhuma. O período inclui a data final e filtra a criação do pedido; a sincronização continua restrita ao status `stock`.

O intervalo pode ser configurado com `orders.sync.interval-ms` e o atraso inicial com `orders.sync.initial-delay-ms`, ambos com padrão `1800000`. Publique API e app juntos, pois a resposta de `/orders/sync` passou a ser um resumo, e a listagem agora usa `GET /orders`.

## Reserva de lotes na separação

Ao atribuir um `PICKER` ativo, a API reserva a quantidade de cada item em lotes com saldo livre e validade conhecida, não vencida, priorizando a menor validade (FEFO). Pode dividir um item entre vários lotes. As reservas aparecem em `itens[].reservas`, com ID do lote, quantidade, validade e localização; os campos antigos de lote representam apenas o primeiro lote.

A quantidade livre é o saldo retornado pelo iApp menos as reservas de outros pedidos do Stockflow. A reatribuição mantém o que já foi fisicamente separado e recalcula a parte ainda não separada, sem duplicar reservas. Uma trava transacional no banco serializa reservas e sincronizações, inclusive em instâncias diferentes da API. A falta de saldo permite reservar parcialmente ou atribuir o pedido sem lotes; uma falha técnica na consulta do iApp reverte toda a atribuição.

A migration V8 cria o controle de reserva e importa os vínculos antigos de pedidos `stock` atribuídos e não cancelados. Até a próxima atribuição, esses vínculos antigos são descontados pelo produto e identificação do lote, conservadoramente quando o código de lote se repetir.

`DELETE /orders/{id}/separador` (ADMIN) retira o separador e libera as reservas. O app pede confirmação. Se produtos ou quantidades de um pedido reservado mudarem na sincronização e ainda não houver separação registrada, as reservas são invalidadas e o pedido volta a aguardar atribuição. Se já houver itens separados, a sincronização exige revisão para preservar o andamento.

A reserva é local ao Stockflow: não bloqueia movimentações feitas no iApp. A conclusão local apenas registra o OK e gera o cupom, sem executar baixa no iApp. Ela não presume que o estoque externo já foi atualizado; a ação administrativa de marcar como faturado confirma a atualização no iApp e libera as reservas locais. Não existe baixa de estoque adicional nesta etapa.

## Separação parcial e lista de separações concluídas

A migration V9 persiste a quantidade fisicamente separada por reserva e a observação por item. Ao atribuir um pedido, a API reserva o que estiver disponível, sem bloquear itens sem estoque. Reservado não significa separado: a quantidade separada começa em zero e é confirmada na tela.

- `PATCH /orders/{id}/separacao`: recebe `submitForCheck` e a lista completa de `items`, com `itemId`, `note` e `reservations` (`reservationId`, `separatedQuantity`). Somente o separador atribuído e o ADMIN podem salvar. Quantidades não podem exceder a reserva. Reservas/itens alterados exigem recarregar a tela.
- `submitForCheck=false`: salva andamento em `separacao`, fora da lista de separações concluídas.
- `submitForCheck=true`: registra a conclusão para conferência no iApp com `separado_com_pendencias` se faltar quantidade, ou `separado` se tudo estiver separado. O status externo permanece `stock`; não há finalização/baixa automática.
- `GET /orders/separados`: consulta a fila com os dois status acima.

Os itens retornam `reservedQuantity`, `separatedQuantity`, `missingQuantity` e `separationNote`. A falta corresponde à quantidade pedida menos a efetivamente separada. As reservas continuam retidas ao enviar para conferência. A reatribuição mantém as quantidades já separadas e tenta completar a reserva disponível.

Uma alteração de produtos/quantidades no iApp pode invalidar reservas ainda não separadas. Se já houver quantidade separada, a sincronização é interrompida com aviso para revisão, preservando o andamento. Falta de estoque não cria solicitação nem ordem de produção nesta etapa.

## Bipagem auditada e cupom de 80 mm

A migration V10 adiciona histórico de bipagens e PDFs de separação. `POST /orders/{id}/bipagens` recebe `reservationId`, `lot` e `quantity` positiva, limitada à reserva. A API verifica o separador autenticado e exige o lote indicado naquela reserva. Registra data/hora do servidor em UTC, nome/ID do operador, produto, lote esperado, lote lido e quantidade. Cada bipagem aceita gera um evento novo; o histórico continua existindo mesmo se uma reserva for substituída.

A separação não aceita quantidade positiva sem uma bipagem válida registrada para aquela reserva. A quantidade salva também não pode exceder a quantidade confirmada na bipagem mais recente. Digitação local ou mudança no app não substitui a validação da API. Os DTOs das reservas retornam `scannedLot`, `scannedAt`, `scannedBy` e `scannedQuantity`.

Ao enviar à conferência, a mesma transação grava um PDF com a fotografia daquele momento. `GET /orders/{id}/cupom` baixa o último cupom salvo, sem recalcular dados para reimpressão. O PDF tem 80 mm de largura, margens de 4 mm, texto com quebras por largura e páginas automáticas de até 297 mm. Contém todos os produtos, quantidades, faltas, observações, lotes indicados e bipados, validade, localização, operadores e histórico das bipagens. Datas são impressas em America/Sao_Paulo e as páginas são numeradas.

O app registra a bipagem online antes da confirmação e disponibiliza o PDF para salvar/compartilhar/imprimir. Imprima todas as páginas em tamanho real (100%), em papel de 80 mm. Não é necessário enviar outra baixa de estoque para gerar o cupom.

## Operação no iApp, busca por produto e cancelamento local

A conferência e a baixa de estoque acontecem no iApp. O Stockflow apenas registra o OK da separação, como `separado` ou `separado_com_pendencias`, e gera o cupom. O campo `submitForCheck` foi mantido no contrato para compatibilidade e significa concluir a separação local; não realiza uma conferência ou movimentação de estoque. A lista `/orders/separados` é apenas o histórico das separações concluídas.

`POST /orders/{id}/itens/{itemId}/buscar-lotes` busca novos lotes somente para o produto daquele item, incluindo outras linhas do mesmo produto no pedido. Recalcula as reservas por validade e mantém o que já foi separado, sem alterar os demais produtos. Pode ser acionado pelo separador atribuído ou pelo ADMIN. O botão salva o andamento antes de buscar; não é possível escolher outro produto ou lote arbitrário.

`POST /orders/{id}/cancelar`, com `reason` obrigatório (até 500 caracteres), cancela o pedido no Stockflow. O ADMIN pode cancelar qualquer pedido; o separador pode cancelar o pedido atribuído a ele. A confirmação libera todas as reservas, mantém bipagens e cupons históricos, registra motivo, operador e data/hora e bloqueia novas alterações ou atribuições. A sincronização preserva o cancelamento local mesmo quando o pedido ainda chega como `stock` do iApp. A migration V11 adiciona a trilha de cancelamento e converte o antigo status `aguardando_conferencia` em `separado`.

O cancelamento no iApp continua sendo uma operação separada feita pelo usuário. Concluir no Stockflow não envia baixa e não antecipa a liberação de reservas baseada somente no clique; a liberação ocorre pela confirmação administrativa em "Marcar como faturado", após verificar que o saldo externo já foi atualizado.

## Confirmação manual de faturamento

`POST /orders/{id}/faturado` é exclusivo do ADMIN e pode ser usado após concluir a separação (`separado` ou `separado_com_pendencias`). A interface pede confirmar que o pedido já foi faturado no iApp e que os saldos dos lotes foram atualizados. Pedidos com pendências exibem esse alerta na confirmação; o administrador confirma a situação real no iApp.

O comando registra o status local `faturado`, operador e data/hora da confirmação. A consulta de disponibilidade passa a ignorar as reservas desses pedidos. As linhas de reserva, quantidades separadas, bipagens e PDF permanecem salvos como histórico. Não há soma, saída ou outra movimentação enviada ao iApp; o saldo real continua vindo dele.

A operação usa a mesma trava transacional das reservas, pode ser repetida sem mudar a data/operador originais e não libera o saldo duas vezes. Pedidos faturados ficam bloqueados para nova separação, bipagem, atribuição e reabertura pela sincronização. A sincronização preserva o registro faturado mesmo se o iApp ainda o devolver como `stock`.

A migration V12 adiciona os dados da confirmação. Os DTOs retornam `billedAt` e `billedByName`; o horário é o da confirmação no Stockflow, e não a data de emissão da nota fiscal no iApp.

## Consulta de estoque por lote, localização e galpão

A tela Estoque oferece os modos Produto, Lote e Localização, com seletor dos depósitos da mesma empresa. `Todos os galpões` é o padrão e não envia filtro de depósito ao iApp. A seleção de um depósito aplica seu ID a cada consulta, inclusive à abertura dos lotes de um produto. Mudar modo, filtro ou texto invalida resultados anteriores; uma consulta atrasada não substitui a seleção atual.

- `GET /stock/depositos`: lista todos os depósitos, percorrendo as páginas da API de configurações.
- `GET /stock/lotes`: aceita `identificacao` (código do lote), `localizacao`, `produtoId` e `depositoId` opcionais, exigindo ao menos um dos três primeiros. Todas as páginas são consultadas, com até 1000 registros por página. Lote e localização incluem registros zerados para consulta; por produto, continuam sendo retornados lotes com saldo positivo. Cada resultado informa `depositoId` e `depositoDescricao`.
- `GET /stock/produtos?descricao=...&depositoId=...`: percorre todas as páginas do catálogo. Ao selecionar um depósito, filtra os produtos pelos lotes com saldo naquele depósito; em Todos, mantém o catálogo completo, inclusive produtos sem lotes. O filtro de depósitos é aplicado ao endpoint de lotes, pois não está documentado no catálogo de produtos.

As rotas antigas de descrição, código, lotes por produto e localização também aceitam `depositoId`. As consultas de lotes por localização/código enriquecem os nomes de produto com cache por consulta, evitando repetir a mesma busca para todos os lotes de um produto. Respostas incompletas do iApp são tratadas como erro, não como lista vazia. O app usa um botão Pesquisar para não disparar consultas paginadas a cada tecla.

A consulta não altera a localização nem o saldo do iApp. Depósitos da mesma empresa são consultados com as mesmas credenciais; não há troca automática de empresa ou Token/Secret.

## Saldo reservado e disponível nas consultas

As consultas de lotes por produto, código, localização e ID retornam três valores: `saldo` (original do iApp), `reservado` (soma das reservas ativas do Stockflow) e `disponivel` (`max(0, saldo - reservado)`). Pedidos faturados ou cancelados não entram na soma, mesmo quando suas reservas permanecem armazenadas como histórico. Quantidades já separadas continuam reservadas até a confirmação de faturamento.

A tela de estoque e o seletor de lotes exibem os três valores. O saldo original não é alterado nem substituído pelo disponível; a seleção de lotes dos pedidos continua descontando suas próprias reservas sobre o saldo bruto, evitando desconto duplicado.

O cálculo consulta totais agrupados por ID do lote em lotes de até 500 IDs e usa uma transação de leitura consistente para os totais. Reservas históricas sem ID externo são conciliadas pelo produto e código do lote, de forma conservadora entre depósitos quando o código se repetir, como já ocorre na alocação dos pedidos. As consultas são informativas; a atribuição continua validando o saldo novamente sob a trava de reservas.

### Inventário e cadastro de lotes (V14)

No app, acessar **Estoque → Contagem e cadastro de lotes**. Pesquisar o produto pelo nome, selecionar o produto e o depósito, informar o código do lote e conferir sua existência no iApp antes de preencher a quantidade física. Os demais campos são localização, descrição, fabricação, validade, custo unitário, NF e observações.

A API resolve o ID selecionado no catálogo do iApp e salva o nome oficial do produto. A contagem conserva o saldo total do iApp naquele instante e a diferença, com precisão de três casas decimais, incluindo lotes zerados. Reservas de pedidos não são subtraídas dessa comparação física. Contagens de lotes existentes não ajustam automaticamente o estoque.

- `GET /inventory/lot?productId=...&lot=...&warehouseId=...`: conferir lote por produto, código exato e depósito.
- `POST /inventory/counts`: salvar contagem com `clientRequestId`, `productId`, `lot`, `warehouseId`, `countedQuantity` e campos opcionais `location`, `lotDescription`, `fabricationDate`, `expiryDate`, `invoice`, `observations`, `unitCost`.
- `GET /inventory/counts?page=0` e `GET /inventory/counts/{id}`: histórico paginado em grupos de 30 e detalhes.
- `POST /inventory/counts/{id}/register`: criar o novo lote no iApp, com quantidade positiva e custo unitário informado. Cadastrar é uma etapa explícita após salvar.
- `POST /inventory/counts/{id}/reconcile`: administrador confere um envio sem confirmação, com `applied`, `externalLotId` (obrigatório quando aplicado) e `evidence`.

Nome/ID do usuário e horários são obtidos pela API, não aceitos do formulário. O histórico distingue quem contou, quem enviou e quando o cadastro foi confirmado. As observações enviadas ao iApp incluem essas referências, os responsáveis pela contagem e pelo envio e os respectivos horários de São Paulo.

Separadores podem salvar contagens e consultar. ADMIN, SUPERVISOR e PRODUCTION podem cadastrar novos lotes. Somente ADMIN reconcilia envios sem confirmação. Há uma intenção persistida antes do POST externo; SENDING/UNCERTAIN bloqueiam repetição e outro cadastro do mesmo produto/lote/depósito. A conferência de SENDING exige pelo menos cinco minutos e verificação de que o envio terminou. O cadastro confirmado é idempotente. Contagens repetidas com o mesmo usuário/chave retornam o registro original; a mesma chave com outros dados é rejeitada.

O app guarda a tentativa localmente por usuário antes de salvar e reutiliza a chave em caso de falha de conexão ou reinício. O histórico é imutável neste módulo. A migration **V14__inventory_counts_and_lot_authorship.sql** deve ser aplicada na implantação. Nenhum teste faz cadastro real no iApp.

### Relatórios operacionais (V15)

A aba **Relatórios**, disponível para ADMIN e SUPERVISOR, consulta `GET /reports/operations?startDate=AAAA-MM-DD&endDate=AAAA-MM-DD`. Oferece filtros de hoje, últimos sete dias, mês atual e intervalo personalizado de até 366 dias, incluindo as duas datas.

O resultado traz ordens de produção concluídas por dia, pedidos separados por dia e no período, e pedidos agrupados pelo ID do separador. Contém também a quantidade conhecida de separações concluídas com pendências. Dias sem conclusões retornam zero. A referência é `America/Sao_Paulo`.

A primeira conclusão de cada documento gera um registro imutável, único por tipo e ID. Rascunhos não contam. Repetir a conclusão, reassociar um separador ou faturar/cancelar posteriormente não duplica nem reatribui o trabalho já registrado. A produção conta após todas as movimentações da integração confirmadas; um plano vazio ou parcialmente concluído não gera uma conclusão. As consultas do relatório usam uma fotografia consistente do banco.

A migration **V15__operational_completion_reports.sql** recupera separações antigas pela primeira emissão de cupom. A autoria histórica não é inferida da atribuição atual: quando indisponível aparece como “Não identificado (histórico)”. Produções antigas concluídas usam a confirmação da integração ou, como alternativa explícita, a data `completed_on`. Registros sem evidência de data são informados à parte e não entram nos totais por período; `updated_at` não é usado como data de conclusão. Pendências históricas desconhecidas não são inventadas.

### Acesso do PWA à API

A configuração CORS aceita, por padrão, `http://localhost:8081` (Expo web) e `http://localhost:4173` (prévia do PWA). Para publicar o frontend em outro domínio, configure `APP_CORS_ALLOWED_ORIGINS` com suas origens completas, separadas por vírgula, por exemplo `https://stockflow.seu-dominio.com`. Não inclua caminhos, credenciais ou curingas. As requisições continuam autenticadas pelo Bearer JWT e pelas permissões dos módulos. `Content-Disposition` é exposto para downloads; cookies não são usados nessa autenticação. Um proxy no mesmo domínio encaminhando `/api/` dispensa CORS entre frontend e backend.
