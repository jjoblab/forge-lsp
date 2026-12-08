# Neovim — démarrer forge-lsp en 5 minutes

## 1. Ce qu'il vous faut

- Neovim 0.9+ (client LSP natif `vim.lsp`).
- Un JDK 17 (`java -version` doit répondre 17+).
- La distribution `forge-lsp-<version>.zip` décompressée — appelons-la
  `/opt/forge-lsp`.

## 2. Le modèle d'espace de travail (recommandé)

À la racine de votre projet :

```sh
./gradlew --init-script init.gradle forgeLspModel
```

Le script (lot L7) écrit `.forge/workspace.json` — sans lui, le serveur
tourne en mode limité et vous le dit.

## 3. La configuration (init.lua)

```lua
-- Un seul serveur, trois langages : forge-lsp (ADR 0010).
local racine_projet = vim.fn.getcwd()

vim.api.nvim_create_autocmd({ "BufReadPost", "BufNewFile" }, {
  pattern = { "*.java", "*.kt", "*.kts", "*.xml" },
  callback = function(ev)
    if vim.lsp.get_clients({ bufnr = ev.buf })[1] then return end
    vim.lsp.start({
      name = "forge-lsp",
      cmd = {
        "java", "-jar", "/opt/forge-lsp/lib/forge-lsp.jar",
        "--stdio", "--workspace", racine_projet,
      },
      root_dir = racine_projet,
      filetypes = { "java", "kotlin", "xml" },
    }, { bufnr = ev.buf })
  end,
})
```

Avec `nvim-lspconfig` (si vous préférez l'ajout manuel d'un serveur
custom) : la même table `cmd`/`filetypes`/`root_dir` dans
`setup({})` — forge-lsp n'a pas encore d'entrée native lspconfig.

## 4. Vérifier

`:LspInfo` doit montrer le client forge-lsp attaché aux buffers `.java`,
`.kt` et `.xml`. Le serveur annonce son chargement de modèle par la
notification `forgeLsp/workspace/changed` (visible avec
`vim.lsp.set_log_level("debug")` puis `:LspLog`).

## Astuce tuyau (Linux/macOS)

Neovim sait aussi se brancher sur le transport tuyau nommé du serveur :

```lua
cmd = { "/opt/forge-lsp/bin/forge-lsp", "--pipe", "/tmp/forge-lsp.sock",
        "--workspace", racine_projet },
```

## Limites honnêtes

- Sans `.forge/workspace.json` : mode limité annoncé (syntaxe,
  structure) — jamais de résultat faux silencieux.
- L'étage 2 Kotlin (K2) n'est pas encore câblé (lot L9) — l'étage 1
  sert complétion, diagnostics sûrs, hover, navigation, renommage,
  formatage, jetons sémantiques, inlay hints, hiérarchies.
