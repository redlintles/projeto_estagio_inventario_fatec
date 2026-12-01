package br.edu.fatec.patrimonio

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SectionHeading(title: String, description: String) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(description, style = MaterialTheme.typography.bodyMedium)
  }
}

@Composable
fun SectionCard(title: String, description: String, content: @Composable ColumnScope.() -> Unit) {
  OutlinedCard(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      SectionHeading(title, description)
      content()
    }
  }
}

fun syncStateLabel(state: String, photoOnly: Boolean = false): String =
  when (state) {
    "PENDING" -> "Aguardando envio"
    "PHOTO_PENDING" ->
      if (photoOnly) "Foto aguardando envio" else "Conferência enviada · foto pendente"
    "PHOTO_ERROR" -> "Foto não enviada · revisão necessária"
    "BLOCKED" -> "Envio bloqueado por permissão"
    "SYNCED" -> "Sincronizado"
    "CONFLICT" -> "Conflito · revisão necessária"
    "ERROR" -> "Erro · revisão necessária"
    "DISCARDED" -> "Tentativa arquivada"
    else -> state
  }

fun assetStatusLabel(status: String): String =
  when (status) {
    "I" -> "Incorporado"
    "A" -> "Ativo"
    "D" -> "Disponibilizado"
    "T" -> "Transferido"
    "B" -> "A baixar"
    "X" -> "Baixado"
    else -> status
  }

private val helpTopics =
  listOf(
    "Começar e conectar" to
      listOf(
        "O endereço do servidor fica em Configurações (engrenagem no topo da tela): informe a API, toque em Testar conexão e depois em Salvar. A faixa acima da leitura mostra a data da base local; toque em Atualizar para baixá-la de novo. Entre com a conta fornecida pelo administrador. As tarefas dependem das permissões configuradas no portal, e não apenas do nome do perfil. Para coletar, solicite Consultar ativos, Realizar inventários e, quando necessário, Adicionar fotos.",
        "No celular físico, informe a API do servidor da instituição. Na demo em rede, use http://IP_DO_PC:3000/api e inicie o PC com npm start (ou ./iniciar.sh). 10.0.2.2 é somente para emuladores.",
        "Na demo por USB, com encaminhamento configurado, use http://127.0.0.1:3000/api e mantenha o cabo conectado. Na instalação LAN, use http://IP_DO_PC:8080/api, sem certificado.",
      ),
    "Base e sincronização" to
      listOf(
        "Atualizar base baixa os dados permitidos da conta: bens, vínculos de unidade/localização e inventários. Confira a data da última atualização antes de sair para a conferência. Alterações em lote feitas no portal aparecem após atualizar. Leituras já salvas preservam a versão original e podem exigir revisão se o cadastro mudou.",
        "Sincronizar agenda o envio das conferências e fotos salvas. Acompanhe o resultado em Pendências; agendar não significa que o envio já terminou.",
        "O Android pode adiar o envio em segundo plano. Mantenha conexão com o servidor e confira o estado das pendências antes de encerrar o inventário no portal.",
      ),
    "Inventário passo a passo" to
      listOf(
        "1. Em Preparar a conferência, selecione a localização. Escolha um inventário aberto ou use Preparar novo inventário enquanto estiver online.",
        "2. Na barra inferior, digite o código ou patrimônio e toque na lupa (ou em Pesquisar no teclado), ou toque em Câmera para ler a etiqueta.",
        "3. Confira a descrição, o patrimônio e a localização do objeto encontrado. Uma leitura de etiqueta não comprova que ela está no objeto correto.",
        "4. Escolha o resultado da conferência. Quando a localização encontrada difere do cadastro, a conferência correta pode atualizar a localização; registre uma divergência se precisar de revisão.",
        "5. Para divergências, informe a descrição encontrada, observações e uma foto. Na conferência correta, a foto é opcional e você pode avaliar a condição física de 1 a 5.",
        "6. Toque em Confirmar na barra inferior. Nova leitura descarta a revisão sem registrar nada. O registro fica salvo no aparelho e será enviado quando houver conexão. Consulte Pendências para confirmar o envio.",
      ),
    "Câmera e busca manual" to
      listOf(
        "Toque em Câmera, na barra inferior, para abrir o leitor em tela inteira. Após reconhecer o código, a câmera fecha automaticamente para você revisar o bem; Fechar câmera ou Voltar retorna à digitação sem registrar conferência. Autorize a câmera quando solicitado. Enquadre o código inteiro, mantenha o aparelho firme e evite reflexos ou sombras na etiqueta.",
        "Se aparecer Código lido seguido de Nenhum ativo encontrado, a leitura ocorreu, mas o número não está na base local. Confira a etiqueta e atualize a base com conexão.",
        "Código único pode se repetir na planilha. Quando houver mais de um resultado, o aplicativo pede a escolha pelo patrimônio. Se houver muitos, digite o NroPatrimonio completo. Nunca escolha apenas pela aparência do código.",
        "Uma embalagem de alimento pode ter um código reconhecível, mas não corresponde necessariamente a um patrimônio cadastrado. Se não conseguir ler, digite o número na barra de busca.",
        "A câmera lê os formatos de barras habilitados no app. QR não está habilitado. A leitura com um equipamento externo ainda não está integrada.",
      ),
    "Identificar e coletar fotos" to
      listOf(
        "Na aba Identificar, busque ou leia a etiqueta para conferir patrimônio, descrição, unidade, localização e situação. Esses dados servem para identificar o objeto durante a coleta.",
        "Com a permissão Adicionar fotos, capture uma imagem e toque em Salvar foto na barra inferior. A foto fica na fila e pode ser enviada depois, sem precisar alterar a situação do bem.",
        "As fotos são preparadas antes de entrar na fila: resolução reduzida, orientação corrigida e metadados removidos. Isso evita arquivos grandes incompatíveis com o servidor.",
        "Disponibilização, reservas, transporte, transferência, baixa, importação, relatórios, permissões e alterações em lote ficam no portal. O celular é um instrumento de coleta.",
      ),
    "Entender as pendências" to
      listOf(
        "Aguardando envio: a conferência está salva apenas no aparelho. Sincronizado: o envio foi concluído.",
        "Conferência enviada · foto pendente: a leitura já chegou ao servidor, mas a foto ainda precisa ser enviada. Não registre a mesma conferência novamente.",
        "Conflito: o registro mudou ou o inventário foi encerrado. Revise a base e o histórico no portal antes de registrar uma nova tentativa.",
        "Erro: confira a mensagem e revise no portal. Em Foto não enviada, a conferência já aceita não é reenviada; Tentar envio novamente retoma apenas a foto. Arquivar tentativa para revisão exige confirmação e preserva o histórico local.",
        "Se a sessão expirar, entre novamente com a mesma conta. Se faltar permissão, peça ao administrador para liberar a tarefa e use Tentar envio novamente. As filas são separadas por conta e endereço do servidor; não altere o endereço enquanto houver pendências sem orientação. Trocar o servidor em Configurações encerra a sessão; a fila do servidor anterior fica guardada no aparelho.",
      ),
    "Lista, progresso e conclusão do inventário" to
      listOf(
        "Ao iniciar, o app guarda a lista de bens Incorporados e Ativos esperados na sala, com patrimônio e descrição. O total é o snapshot inicial e não muda durante a coleta. A lista diminui depois de confirmar o resultado do bem.",
        "Se não encontrar um bem esperado, toque em Não encontrei ao lado dele e confirme. O registro de ausência funciona offline e não dá baixa nem muda a localização oficial. A barra separa encontrados, não encontrados e quantos ainda faltam registrar.",
        "Inventário inicial: se nenhum bem tinha a sala como localização, a lista começa vazia e a leitura continua liberada. Cada bem lido e confirmado passa a constar nesta sala. Bens lidos fora da lista também são adicionados à sala.",
        "Quando todos os bens esperados têm resultado, o app avisa, mas a sessão continua aberta para ler bens extras. Toque em Concluir inventário quando terminar; depois aguarde Inventário concluído e sincronizado. Fotos com erro ou conflitos impedem a conclusão no servidor: revise em Pendências.",
        "Cancelar inventário (menu ⋮ do cartão do inventário) pede confirmação e guarda um pedido na fila. O servidor preserva os resultados já aceitos; leituras locais ainda não enviadas serão arquivadas. Sem conexão, a sala só é liberada depois de sincronizar o cancelamento.",
        "Por padrão o servidor bloqueia outra sessão na mesma sala. Retome sua sessão aberta ou aguarde o responsável concluir/cancelar e sincronizar. Somente o responsável ou um administrador pode modificar a sessão. O administrador pode desativar a proteção em Parâmetros, assumindo os riscos de trabalho duplicado e conflitos.",
      ),
    "Trabalhar sem conexão" to
      listOf(
        "Faça login, atualize a base e prepare ou selecione um inventário enquanto houver conexão. A preparação de inventários exige acesso ao servidor; as operações administrativas ficam no portal.",
        "A busca na base local, a leitura pela câmera e o registro de conferências funcionam offline. A fila permanece no aparelho após fechar e abrir o app.",
        "Sincronize todos os aparelhos antes de encerrar o inventário no portal. Uma sessão encerrada recusa leituras posteriores, mesmo que coletadas antes.",
        "Não desinstale o app nem limpe seus dados enquanto houver pendências. Sair da conta preserva a fila; entre novamente com a mesma conta para enviá-la.",
      ),
    "Resolver problemas de acesso" to
      listOf(
        "Timeout ou falha de conexão: confira o endereço da API, se o servidor está ligado e se o celular alcança a rede do servidor. localhost no celular é o próprio celular.",
        "Base vazia: peça ao administrador para importar os ativos no portal e depois toque em Atualizar base. Criar uma localização não cria ativos.",
        "Opção indisponível: confira as permissões da conta, o status do bem e se um inventário aberto foi selecionado. Somente Incorporados e Ativos permitem conferência. Se o servidor mudar os vínculos enquanto você estiver offline, a versão salva pode gerar conflito e exigir revisão no portal.",
        "Ao terminar em um aparelho compartilhado, abra Configurações (engrenagem no topo) e toque em Sair da conta. As pendências dessa conta são preservadas.",
      ),
  )

@Composable
fun MobileHelp() {
  SectionHeading(
    "Ajuda do aplicativo",
    "Instruções disponíveis neste aparelho, mesmo sem conexão. Toque em um assunto para ler.",
  )
  helpTopics.forEach { (title, paragraphs) ->
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(modifier = Modifier.fillMaxWidth(), onClick = { expanded = !expanded }) {
          Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
          Text(if (expanded) "−" else "+")
        }
        if (expanded) paragraphs.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
      }
    }
  }
}
