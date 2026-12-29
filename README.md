# SIGAA UNIR — Site de Download, Painel Admin & Releases

- **Site (Firebase Hosting):** `https://sigaa-8ee0a.web.app`
- **Painel Admin:** `https://sigaa-8ee0a.web.app/admin`
- **Download direto do APK mais recente:**
  `https://github.com/ER1C52x/sigaa-unir-releases/releases/latest/download/app-release.apk`
- **Manifesto de atualização (para o app Android):**
  `https://sigaa-8ee0a.web.app/latest.json`

## Ativar deploy automático no Firebase Hosting (1 vez só)
1. No GitHub, abra este repositório → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**.
2. Nome: `FIREBASE_SERVICE_ACCOUNT_SIGAA_8EE0A`
3. Valor: cole todo o conteúdo do arquivo JSON da conta de serviço do Firebase (`sigaa-8ee0a`).
4. Clique em **Add secret**.

Pronto! A partir daí, toda alteração enviada para `main` (incluindo `latest.json`, `site-config.json`, `index.html` ou `admin.html`) publica automaticamente no Firebase Hosting.

## Como editar o site sem código
1. Abra `https://sigaa-8ee0a.web.app/admin` (ou `public/admin.html`).
2. Edite textos, banner, cor do tema, capturas de tela, novidades, correções e link do APK.
3. Clique em **Pré-visualizar site** para conferir.
4. Baixe `latest.json` e/ou `site-config.json`, substitua na pasta `public/` aqui no GitHub e faça commit — o site atualiza sozinho!

> **Segurança:** Nunca suba `sigaa-release.keystore` nem chaves privadas em repositórios públicos.
