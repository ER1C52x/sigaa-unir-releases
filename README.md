# SIGAA UNIR — Aplicativo Android (Não Oficial)

> **⚠️ Aviso de Isenção de Responsabilidade (Disclaimer):**
> Este é um **projeto estudantil independente e não oficial**, desenvolvido sem qualquer vínculo, afiliação, parceria ou endosso da **Universidade Federal de Rondônia (UNIR)**. Todas as marcas citadas pertencem aos seus respectivos detentores. O aplicativo funciona apenas como uma interface móvel nativa para que cada estudante acesse a própria conta diretamente nos servidores oficiais da instituição.

[![Download Page](https://img.shields.io/badge/Download-sigaa--8ee0a.web.app-055BED?style=for-the-badge)](https://sigaa-8ee0a.web.app)
[![License: MIT](https://img.shields.io/badge/License-MIT-green?style=for-the-badge)](./LICENSE)
[![Privacy Policy](https://img.shields.io/badge/Privacidade-100%25%20An%C3%B4nimo-0D7A47?style=for-the-badge)](./PRIVACY.md)

---

## 📱 Sobre o Aplicativo

O **SIGAA UNIR App** é um cliente Android nativo construído em **Kotlin + Jetpack Compose (Material 3 Expressive)** para facilitar o acesso dos estudantes da UNIR às principais funções acadêmicas no celular e tablet:

- **Turmas Virtuais:** aulas, tópicos, notícias, notas, frequência real, materiais (com visualizador interno de PDF e imagens), tarefas (incluindo envio de arquivos), questionários, enquetes, participantes e estatísticas.
- **Notas & Atividades:** resumo de médias, prazos centralizados e lembretes personalizados.
- **Portal UNIR:** Carteirinha e cardápio do RU (com cache offline), Caixa Postal em formato de chat, Matrícula/Rematrícula Online com contagem regressiva, Avaliações Institucionais nativas, Calendário Acadêmico, Biblioteca, Atividades Complementares, Pesquisa, Extensão, Monitoria, Bolsas/SAE e Estágios.
- **Experiência Nativa:** 12 temas de cores inspirados no do SIGAA, modo claro/escuro, gestos preditivos, modo offline em cache local e suporte adaptado para tablets e modo paisagem.

---

## 🔒 Segurança e Privacidade (100% Anônimo)

A transparência é prioridade absoluta neste projeto — todo o código-fonte do app e do SDK está disponível neste repositório em [`android/`](./android/) para auditoria pública:

- **Conexão direta com a UNIR:** seu login, senha, CPF, matrícula, notas, frequência, mensagens e arquivos trafegam **exclusivamente** entre o seu dispositivo e os servidores oficiais (`sigaa.unir.br` e `ru.unir.br`).
- **Criptografia local:** quando o usuário opta por manter a sessão conectada, as credenciais ficam armazenadas apenas no próprio aparelho com **`Android Keystore AES-256-GCM`**.
- **Telemetria técnica 100% anônima (opcional):** o app **nunca** coleta nome, curso, CPF, matrícula, senha ou dados acadêmicos. Apenas dados técnicos anônimos (UUID aleatório da instalação, tipo `Celular`/`Tablet`, modelo do aparelho, versão do Android, versão do app e contagem de acessos) são enviados para suporte e otimização de layout — com **exclusão automática após 30 dias** de inatividade e botão **"Desativar e apagar meus dados"** direto no app.

Leia a política completa em [**PRIVACY.md**](./PRIVACY.md).

---

## 📂 Estrutura do Repositório

```text
├── android/            # Código-fonte completo do App Android (:app) e SDK (:sigaa-sdk)
├── public/             # Página de download hospedada no Firebase Hosting
├── firestore.rules     # Regras de segurança do Cloud Firestore (sem PII, retenção 30d)
├── PRIVACY.md          # Política de Privacidade completa (espelho do app e do site)
└── LICENSE             # Licença MIT
```

---

## 🛠️ Como Compilar a Partir do Código-Fonte

Requisitos: **JDK 17+** e **Android SDK (API 36)**.

```bash
cd android
./gradlew :sigaa-sdk:test :app:testDebugUnitTest :app:assembleDebug
```

O APK de debug será gerado em `android/app/build/outputs/apk/debug/`. Para builds de release assinados, configure as variáveis de ambiente `SIGAA_KS_PATH`, `SIGAA_KS_PASS` e `SIGAA_KEY_ALIAS` com sua própria keystore (nenhuma chave privada de assinatura é incluída neste repositório).

---

## ✉️ Contato e Remoção de Dados

Para dúvidas, sugestões, relatos de bugs, contato institucional (DTI/UNIR) ou solicitações relacionadas à privacidade (LGPD):

- **E-mail:** [ericrenan714@gmail.com](mailto:ericrenan714@gmail.com)
- **Página oficial de download:** https://sigaa-8ee0a.web.app
- **Releases / APKs:** https://github.com/ER1C52x/sigaa-unir-releases/releases
