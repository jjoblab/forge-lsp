# Emacs — démarrer forge-lsp en 5 minutes

## 1. Ce qu'il vous faut

- Emacs 27+ avec **lsp-mode** (ou Eglot, voir plus bas).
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

## 3. La configuration (lsp-mode, init.el)

```elisp
(use-package lsp-mode
  :hook ((java-mode kotlin-mode nxml-mode) . lsp-deferred)
  :custom
  (lsp-enable-file-watchers nil)   ;; le serveur surveille son modèle lui-même
  :init
  (setq lsp-language-id-configuration
        '(("\\.java\\'" . "java")
          ("\\.kt\\'" . "kotlin")
          ("\\.kts\\'" . "kotlin")
          ("\\.xml\\'" . "xml")))
  (lsp-register-client
   (make-lsp-client
    :new-connection (lsp-stdio-connection
                     (lambda ()
                       `("java" "-jar" "/opt/forge-lsp/lib/forge-lsp.jar"
                         "--stdio"
                         "--workspace" ,(lsp-workspace-root))))
    :major-modes '(java-mode kotlin-mode nxml-mode)
    :server-id 'forge-lsp)))
```

## Variante Eglot

```elisp
(with-eval-after-load 'eglot
  (add-to-list 'eglot-server-programs
               '((java-mode kotlin-mode nxml-mode)
                 . ("java" "-jar" "/opt/forge-lsp/lib/forge-lsp.jar"
                    "--stdio" "--workspace" "/chemin/du/projet"))))
```

(Eglot lance un serveur par mode majeur : trois sessions forge-lsp
peuvent coexister — chacune est indépendante et honnête.)

## 4. Vérifier

`M-x lsp` (ou ouvrir un `.java` avec le hook) : le tampon s'attache,
`forgeLsp/workspace/changed` marque le chargement du modèle, les
diagnostics suivent dans le modeline.

## Limites honnêtes

- Sans `.forge/workspace.json` : mode limité annoncé — jamais de
  résultat faux silencieux.
- Le renommage inter-buffers suit les capacités annoncées à
  `initialize` : ce qui n'est pas annoncé n'est pas servi.
