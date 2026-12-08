# Helix — démarrer forge-lsp en 5 minutes

## 1. Ce qu'il vous faut

- Helix 23.03+ (support `command`/`args` dans les langues).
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

## 3. La configuration (~/.config/helix/languages.toml)

Helix démarre un serveur PAR LANGUE : pointez les trois vers le MÊME
processus-type forge-lsp (chaque fichier ouvert lance sa session —
Helix ne partage pas, chaque instance est indépendante et honnête).

```toml
[language-server.forge-lsp-java]
command = "java"
args = [
  "-jar", "/opt/forge-lsp/lib/forge-lsp.jar",
  "--stdio", "--workspace", ".",
]

[language-server.forge-lsp-kotlin]
command = "java"
args = [
  "-jar", "/opt/forge-lsp/lib/forge-lsp.jar",
  "--stdio", "--workspace", ".",
]

[language-server.forge-lsp-xml]
command = "java"
args = [
  "-jar", "/opt/forge-lsp/lib/forge-lsp.jar",
  "--stdio", "--workspace", ".",
]

[[language]]
name = "java"
language-servers = ["forge-lsp-java"]

[[language]]
name = "kotlin"
language-servers = ["forge-lsp-kotlin"]

[[language]]
name = "xml"
language-servers = ["forge-lsp-xml"]
```

(`--workspace .` se résout au répertoire où Helix lance le serveur —
préférez le chemin absolu de votre projet si vous ouvrez plusieurs
espaces.)

## 4. Vérifier

Ouvrez un `.java` : `:lsp-status` (barre de mode) doit montrer
forge-lsp. Le premier chargement du modèle est annoncé par
`forgeLsp/workspace/changed` ; les diagnostics suivent.

## Astuce

Une seule distribution `forge-lsp` suffit aux trois langages — c'est le
serveur trois-langages (ADR 0010) ; les distributions par langage
(`forge-lsp-java.jar`…) existent si vous voulez un empreinte plus
légère par serveur.

## Limites honnêtes

- Sans `.forge/workspace.json` : mode limité annoncé — un diagnostic
  d'information vous le dit dans le journal du serveur.
- Le tuyau nommé (`--pipe`) n'est pas encore supporté par Helix : les
  transports utiles ici sont `--stdio` (défaut) et `--socket`.
