# SIGAA UNIR — SDK Kotlin & App Android v3.0.0 (Material 3 Expressive)

Projeto multi-módulo em Kotlin contendo:

1. **`:sigaa-sdk`** — Biblioteca Kotlin JVM pura (`sigaa-sdk.jar`) com cliente assíncrono completo para o SIGAA UNIR (`sigaa.unir.br`), reutilizável em Android, Desktop, CLI ou backend.
2. **`:app`** — Aplicativo Android nativo em **Jetpack Compose + Material 3 Expressive (ME3)** (`material3:1.5.0-alpha10`), com as **12 cores oficiais sincronizadas com o portal SIGAA**, Dynamic Color (Material You), `MaterialExpressiveTheme`, `MotionScheme.expressive()`, login automático instantâneo estilo Instagram, renovação automática de sessão com pílula de contagem regressiva, visualizadores internos de PDF e Imagem com zoom + downloads silenciosos, e layout adaptativo.

---

## Novidades & Funcionalidades Completas (v3.0.0)

### 1. SDK (`br.unir.sigaa.sdk.SigaaClient`)
- **Autenticação, Persistência & Auto-renovação**: Login `verTelaLogin.do` → `logar.do`, reaproveitamento criptografado de `JSESSIONID` (`tryRestoreSession`), renovação silenciosa (`renewSessionSilently`), detecção automática do tema de cor do portal (`1..12`), e serialização via `Mutex` para o JSF 1.2.
- **Dados Pessoais & Perfil**: Consulta e edição de `dados_discente.jsf` (`getPersonalDataForm`, `updatePersonalData` — endereço, telefones, e-mail, dados bancários), edição do perfil acadêmico (`perfil.jsf`) e upload de foto.
- **Matrícula / Rematrícula Online & Matriz Curricular**: `getEnrollmentOnlineState()`, `submitEnrollmentSelection()`, `getCurriculumStructure()`, `getEnrollmentReceipt()`, `searchCurricularComponents()`.
- **Atividades Complementares**: `getComplementaryActivities()` e `registerComplementaryActivity()` com upload `multipart/form-data` do certificado PDF.
- **Caixa Postal Completa**: `getMailboxPage(folder, page)` (`Entrada`, `Enviadas`, `Lixeira`), paginação, `readMailboxMessage()`, `sendMailboxMessage()`, `markAllMailboxRead()`, `deleteMailboxMessage()`, `downloadMailboxAttachment()`.
- **Turma Virtual (12 seções)**: Principal, Notícias, Notas, Frequência, Materiais (Arquivos + ZIP, Conteúdo Web, Referências, Vídeos), Atividades (Tarefas + envio real `multipart`, Avaliações, Questionários, Enquetes com voto real), Plano de Curso, Programa, Grupo, Participantes, Fóruns e Estatísticas (Cewolf PNG + Linha do Tempo).
- **Portal UNIR**: Boletim Global, 8 Índices Acadêmicos + gráficos, Documentos Oficiais PDF (Histórico, Declaração de Vínculo, Atestado de Matrícula), Calendário Acadêmico, Biblioteca (empréstimos, renovação, pesquisa no acervo), Oportunidades/Bolsas e Vínculos.

### 2. App Android (`br.unir.sigaa.app`)
- **Login Instantâneo & Monitor de Sessão**: Entra direto no feed após o primeiro login; quando a sessão do SIGAA se aproxima dos 35 min, exibe uma **pílula discreta no cabeçalho (`⏱ X min` → `Renovando...`)** e renova o login silenciosamente em segundo plano.
- **Downloads Silenciosos & Visualizadores com Zoom**:
  - **PDF**: `InternalPdfViewerSheet` com zoom por pinça/duplo toque (`1x–4x`), botões `+/-`, contador de páginas e botão explícito **Baixar**.
  - **Imagens & Gráficos**: `InternalImageViewerSheet` com zoom por pinça/duplo toque e botão **Baixar**.
  - **Sem abertura forçada**: Word, Excel, ZIP, Imagens e anexos salvam silenciosamente em `Downloads/SIGAA_UNIR` (com botão opcional `"Abrir"` na Snackbar).
- **Atividades Sincronizadas**: Aba `Atividades` dividida em **Do SIGAA** (tarefas/provas reais das disciplinas atuais com contagem regressiva e atalho direto de envio) e **Minha Agenda**.
- **Calculadoras Acadêmicas**: **Simulador de Notas** (meta `6,0` ou `7,0` + cálculo do Exame Final) e **Calculadora de Faltas** (regra 25% UNIR com barra de risco).
- **Portal UNIR em Hub (2 colunas)**: Acesso direto a *Caixa Postal*, *Matrícula & Matriz* (com WebView oficial autenticada), *RU / SIPAC & Biblioteca Digital* (SSO via cookie `JSESSIONID`), *Complementares & Bolsas*, *Calendário*, *Biblioteca*, *Buscar Disciplinas* e *Vínculos*.
- **Cache de Fotos em Disco (`DiskAvatarCache`)**: Carregamento instantâneo (0 ms) mesmo offline.
- **Widget & Ícone Adaptativo**: Widget `SigaaTodayWidgetProvider` com a cor oficial do SIGAA, botão `↻` atualizar e toque direto na aula; ícone adaptativo personalizado com camada monocromática para Android 13+.
- **Segurança**: Android Keystore AES-256-GCM (`SecureCredentialStore`) + `BiometricPrompt`.

---

## Como Compilar e Testar

```bash
# 1. Rodar testes unitários do app + testes do SDK (adicione SIGAA_USER e SIGAA_PASS para teste live)
./gradlew :sigaa-sdk:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin

# 2. Gerar APK Debug
./gradlew :app:assembleDebug

# 3. Gerar APK Release assinado e otimizado com R8
./gradlew :app:assembleRelease

# 4. Instalar no celular conectado via ADB
adb install -r app/build/outputs/apk/release/app-release.apk
```
