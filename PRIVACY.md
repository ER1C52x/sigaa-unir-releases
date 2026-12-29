# Política de Privacidade — SIGAA UNIR App (Não Oficial)

**Última atualização:** 29/12/2026  
**Desenvolvedor / Responsável:** Eric Renan  
**Contato (LGPD e suporte):** [ericrenan714@gmail.com](mailto:ericrenan714@gmail.com)  
**Repositório público (código-fonte auditável):** https://github.com/ER1C52x/sigaa-unir-releases

---

## 1. Natureza do Aplicativo

O **SIGAA UNIR App** é um aplicativo estudantil independente e **não oficial**, sem vínculo, afiliação ou endosso da Universidade Federal de Rondônia (UNIR).

---

## 2. O que NUNCA coletamos

O aplicativo opera de forma **100% anônima**. Nós **nunca** coletamos, armazenamos em servidor próprio ou compartilhamos com terceiros:

- Nome completo, curso, período ou foto de perfil;
- Usuário, CPF, RG, e-mail, número de matrícula ou senha do SIGAA;
- Notas, histórico escolar, frequência, turmas, tarefas, arquivos, comprovantes ou mensagens da Caixa Postal;
- Dados bancários ou informações do Restaurante Universitário (RU).

Todas essas informações trafegam **diretamente** entre o seu dispositivo Android e os servidores oficiais da UNIR (`sigaa.unir.br` e `ru.unir.br`). Quando você ativa *"Manter conectado"*, suas credenciais ficam salvas **exclusivamente no seu celular**, cifradas com **Android Keystore AES-256-GCM**.

---

## 3. Quais dados técnicos anônimos são enviados ao Firebase e para quê

Para dar suporte técnico, entender se os estudantes utilizam mais **celular ou tablet** (otimizando o layout para telas grandes e pequenas), identificar versões antigas do app e corrigir problemas de compatibilidade no Android, o aplicativo envia **somente dados técnicos anônimos** ao banco Cloud Firestore do projeto (`sigaa-8ee0a`):

| Campo enviado | Exemplo | Finalidade |
| --- | --- | --- |
| `installId` | UUID v4 aleatório | Diferenciar instalações únicas sem vínculo com o usuário |
| `appVersion` / `versionCode` | `4.9.0` / `27` | Acompanhar adoção de atualizações e versões obsoletas |
| `deviceType` | `Celular` ou `Tablet` | Otimizar a interface para celulares e tablets |
| `deviceModel` | `Samsung SM-S918B` | Investigar bugs específicos de fabricantes/modelos |
| `androidVersion` | `Android 15 (API 35)` | Manter compatibilidade entre versões do Android |
| `loginCount` | `12` | Medir frequência agregada de uso do aplicativo |
| `firstSeenAt` / `lastSeenAt` | Data/hora UTC | Identificar instalações ativas e aplicar expiração de 30 dias |
| `expiresAt` | Timestamp (+30 dias) | Controle de exclusão automática após 30 dias de inatividade |

As regras de segurança do banco de dados ([`firestore.rules`](./firestore.rules)) rejeitam tecnicamente qualquer campo fora dessa lista, impedindo o envio de dados pessoais (PII) e restringindo a leitura apenas ao desenvolvedor autenticado.

---

## 4. Retenção e Exclusão Automática em 30 Dias

Os dados técnicos detalhados do dispositivo (`deviceModel`, `deviceType`, `androidVersion`, datas/horários e `installId`) são **excluídos automaticamente após 30 dias sem uso**.

Após a exclusão, permanece no painel administrativo **apenas o número histórico agregado** de quantas instalações já utilizaram o aplicativo — sem qualquer dado de modelo, dispositivo ou horário.

---

## 5. Controle Total pelo Usuário (Desativar e Apagar Dados)

Você pode gerenciar sua privacidade a qualquer momento dentro do aplicativo, tanto na **Tela de Login → Aviso de Privacidade** quanto em **Perfil → Aviso de Privacidade**:

1. **Desativar estatísticas:** desligue o interruptor *"Estatísticas técnicas anônimas"* para interromper novos envios.
2. **Desativar e apagar meus dados:** toque em *"Desativar e apagar meus dados"* para desligar a coleta e **apagar imediatamente** o registro técnico da sua instalação no Firebase.

---

## 6. Direitos do Titular (LGPD — Lei nº 13.709/2018) e Contato

Mesmo com a coleta restrita a metadados técnicos anônimos, você pode entrar em contato a qualquer momento para tirar dúvidas, reportar questões de segurança ou solicitar esclarecimentos através do e-mail:

**ericrenan714@gmail.com**
