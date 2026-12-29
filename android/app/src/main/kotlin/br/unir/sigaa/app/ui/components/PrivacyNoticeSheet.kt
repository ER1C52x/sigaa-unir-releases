package br.unir.sigaa.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

const val SIGAA_PRIVACY_CONTACT_EMAIL = "ericrenan714@gmail.com"
const val SIGAA_GITHUB_REPO_URL = "https://github.com/ER1C52x/sigaa-unir-releases"

/**
 * Modal completo e transparente de Aviso de Privacidade (Material 3 Expressive).
 * Acessível tanto no rodapé da tela de Login quanto na aba Perfil.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PrivacyNoticeSheet(
    telemetryEnabled: Boolean,
    isDeletingTelemetry: Boolean = false,
    onToggleTelemetryEnabled: (Boolean) -> Unit,
    onDisableAndDeleteData: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSigaaHaptics()
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PrivacyTip, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
                Column {
                    Text(
                        text = "Aviso de Privacidade",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "App independente e não oficial • Sem vínculo com a UNIR",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PrivacyBulletRow(
                        icon = Icons.Rounded.Lock,
                        title = "1. O que NUNCA é coletado",
                        body = "O aplicativo é 100% anônimo. NUNCA coletamos nem enviamos a terceiros seu nome, curso, senha, CPF, matrícula, notas, frequência, histórico, mensagens da Caixa Postal, foto ou arquivos. Tudo isso permanece somente no seu aparelho (credenciais cifradas com Android Keystore AES-256-GCM) e trafega exclusivamente direto para os servidores oficiais da UNIR (sigaa.unir.br e ru.unir.br).",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    PrivacyBulletRow(
                        icon = Icons.Rounded.Devices,
                        title = "2. O que realmente vai para o Firebase e para quê",
                        body = "Para ajudar no suporte técnico, descobrir se os estudantes usam mais celular ou tablet, otimizar o layout para diferentes telas e acompanhar qual versão do app/Android precisa de correções, o aplicativo envia apenas dados técnicos anônimos ao banco Firebase do projeto (sigaa-8ee0a):\n• Identificador aleatório da instalação (UUID sem relação com sua conta)\n• Tipo do dispositivo (Celular ou Tablet), modelo do aparelho e versão do Android\n• Versão do app, contagem de acessos e data do primeiro/último acesso.",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    PrivacyBulletRow(
                        icon = Icons.Rounded.AutoDelete,
                        title = "3. Exclusão automática em 30 dias",
                        body = "Os dados técnicos detalhados do dispositivo (modelo, tipo, versão e datas/horários) são excluídos automaticamente após 30 dias de inatividade. No histórico do painel fica mantido apenas o número agregado de instalações que utilizaram o app, sem nenhuma informação do aparelho ou horário.",
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    PrivacyBulletRow(
                        icon = Icons.Rounded.MailOutline,
                        title = "4. Contato do desenvolvedor e código aberto",
                        body = "Dúvidas, sugestões ou solicitações relacionadas à privacidade (LGPD): $SIGAA_PRIVACY_CONTACT_EMAIL.\nO código-fonte do aplicativo é público e auditável no GitHub.",
                    )
                }
            }

            // Ações rápidas de contato e auditoria no GitHub
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SIGAA_PRIVACY_CONTACT_EMAIL"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Email, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Contato", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        haptics.tap()
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(SIGAA_GITHUB_REPO_URL))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Rounded.Code, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("GitHub", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(14.dp))
                }
            }

            Text(
                text = "Controle de estatísticas",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Estatísticas técnicas anônimas",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Apenas tipo (Celular/Tablet), modelo, Android, versão e acessos. Nenhum dado pessoal.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = telemetryEnabled,
                            enabled = !isDeletingTelemetry,
                            onCheckedChange = {
                                haptics.toggle(it)
                                onToggleTelemetryEnabled(it)
                            },
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                    FilledTonalButton(
                        onClick = {
                            haptics.reject()
                            onDisableAndDeleteData()
                        },
                        enabled = !isDeletingTelemetry,
                        shape = CircleShape,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                    ) {
                        if (isDeletingTelemetry) {
                            LoadingIndicator(modifier = Modifier.size(18.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                            Spacer(Modifier.width(8.dp))
                            Text("Apagando dados...")
                        } else {
                            Icon(Icons.Rounded.DeleteForever, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Desativar e apagar meus dados")
                        }
                    }
                }
            }

            Button(
                onClick = { haptics.tap(); onDismiss() },
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Text("Fechar")
            }
        }
    }
}

@Composable
private fun PrivacyBulletRow(
    icon: ImageVector,
    title: String,
    body: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp).size(20.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
