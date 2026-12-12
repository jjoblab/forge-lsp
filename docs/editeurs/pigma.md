# Pigma — embarquer forge-lsp dans un éditeur maison (Android ou JVM)

Pigma est le framework d'éditeur de la famille (complétion au doigt, plis,
gouttière, minimap, thèmes) et il embarque DÉJÀ son client LSP : le module
`jo.pigma.lsp` (`LspSession`, `LspWorkspace`) et la façade `LspEditor`
(module éditeur) qui branche tout : diagnostics à la gouttière, complétion
protocole, **aller-à la définition** (`setCodeNavigator`), **ampoule des
corrections** (`setServerQuickActionProvider`) — l'hôte n'a RIEN à câbler
de ces deux-là, la façade s'en charge.

Ce qui manque à un hôte, ce sont TROIS gestes : assembler le serveur,
poser la définition in-process, attacher la façade. Les voici.

## 1. Les bibliothèques

Le pont vit dans le processus de l'hôte — pas de distribution, pas de
fils : les NEUF bibliothèques publiées (branche `maven`, ADR 0013) :

```kotlin
// settings.gradle.kts de l'hôte
maven(url = "https://raw.githubusercontent.com/jjoblab/forge-lsp/maven/") {
    content { includeGroup("jo.forge.lsp") }
}
```

```kotlin
// les moteurs que l'hôte sert (java et/ou kotlin et/ou xml)
implementation("jo.forge.lsp:lsp-core:0.2.0")
implementation("jo.forge.lsp:engine-java:0.2.0")
implementation("jo.forge.lsp:engine-kotlin:0.2.0")
// ecj-art reste compileOnly côté engine-java : l'hôte l'ajoute —
// servi par la MÊME branche maven (jo.forge:ecj-art, recopié du dépôt forge)
implementation("jo.forge:ecj-art:3.40.0-1")
```

Sur ART, le classpath dexé des mêmes bibliothèques marche tel quel (la
combinaison mesurée par l'ADR 0004) — le moteur Kotlin étage 2 (K2) se
provisionne à part (ADR 0011).

## 2. Le pont in-process (lot L15)

`LspWorkspace.inProcess(name, Supplier<LanguageServer>)` monte la liaison
par DEUX lanceurs sur tubes croisés (`LspSession.beside`) — le serveur vit
dans la même machine, aucun processus fils. **Le serveur forge-lsp
implémente `LanguageClientAware`** : c'est LE contrat par lequel le pont
branche le client (lsp4j ne le câble jamais à la place du lanceur, et le
`beside()` de Pigma ne le pose QUE sur ce contrat). Sans lui, l'hôte ne
recevrait ni diagnostics publiés, ni messages, ni `workspace/applyEdit`.

```kotlin
import jo.forge.lsp.core.LspServerFactory
import jo.forge.lsp.core.ServerOptions
import jo.forge.lsp.engine.java.adapter.EngineJava
import jo.forge.lsp.engine.kotlin.adapter.EngineKotlin
import jo.pigma.lsp.LspWorkspace

// 1. Assembler le serveur (les moteurs du hôte, le modèle de l'espace).
val construit = LspServerFactory.build(
    source,                          // ModelSource de l'hôte (voir §3)
    ServerOptions(lowMemory = true), // le mode appareil citoyen
    engineFactories = mapOf(
        "java" to { EngineJava() },
        "kotlin" to { EngineKotlin() },
    ),
)

// 2. La définition in-process : le registre Pigma monte la liaison.
val definition = LspWorkspace.inProcess("forge-lsp") { construit.server }
```

Un client branché par `connect` reçoit TOUT le protocole standard
(diagnostics, `applyEdit`, `showMessage`, progression) ; seule la
notification forge `forgeLsp/workspace/changed` exige le canal forge —
sur un client standard elle se tait (dégradation honnête, sans erreur).

## 3. Le modèle d'espace de travail

Le serveur vit du modèle neutre (schéma `workspace-model`). Deux voies :

- **`ModelSource` direct** (recommandé sur l'appareil) : l'hôte implémente
  le SPI (`initialLoad`, `startWatching`, `stop`) — le modèle émis par le
  moteur de build Forge, un fichier `forge-lsp.json`, ou la synthèse des
  scripts Gradle du projet (voir `fournisseurs.md`, § L'adaptation vers le
  serveur) ;
- **le modèle EN LIGNE** (ADR 0012) : un hôte sans système de fichiers
  réel (SAF) annonce son modèle dans `initializationOptions.
  workspaceModel` — l'objet JSON lui-même ou le chemin d'un miroir.

Sans modèle : le serveur continue en mode limité et LE DIT
(`window/showMessage` — le message arrive au toast de l'hôte par le pont
du §2).

## 4. L'attache par document (l'éditeur complet)

```kotlin
val editor = LspEditor.attach(editorView)      // la façade de Pigma
editor.attachToWorkspace(workspace, definition, uri, languageId)
```

La façade branche alors ELLE-MÊME `setCodeNavigator` (l'aller-à) et
`setServerQuickActionProvider` (l'ampoule) : chaque entrée ne se montre
que sur la capacité DÉCLARÉE par `initialize` (fusion ADR 0007 — les
goto de `textDocument/definition`, les références, le renommage, le
formatage ; les correctifs de `textDocument/codeAction`).

**Le popup d'import** (le chemin le plus demandé) : les diagnostics
publiés par le serveur portent le code ECJ (`ecj:16777218`) et leurs
arguments structurés dans `data` (`{"arguments":["VersionJava"],…}`) —
le client Pigma rend le diagnostic D'ORIGINE en contexte de codeAction
(`diagnosticsOfContext` : même plage, même message), et le serveur y
relit code ET arguments pour servir « Importer VersionJava
(jo.forge.ecjart.compat.VersionJava) » avec son édition prête. Ce
contract d'aller-retour (lot L15) est éprouvé par les tests d'assemblage
`server-java` (`AssemblageJavaTest`).

**Un hôte qui ne veut PAS de la façade** branche ses propres écouteurs :
`view.setCodeNavigator` et `view.setServerQuickActionProvider` reçoivent
des implémentations qui interrogent `LspSession.definition(...)` /
`LspSession.codeActions(...)` — mais alors c'est l'hôte qui gère le
gardien de capacité (demander une méthode non déclarée offense le
protocole). La façade existe pour ça.

## 5. Les particularités appareil

- `--low-memory` / `ServerOptions(lowMemory = true)` : ordonnanceur à UN
  fil, budget basse priorité ;
- `--cache-dir` / `ServerOptions(cacheDir = …)` : l'index persistant Java
  (les FQCN des dépendances) vit sous le répertoire donné — la fabrique
  pose la propriété `forge.lsp.cache.dir` elle-même ;
- le pack ART (`fiche codeide.md`) reste la voie si l'hôte préfère un
  serveur en PROCESSUS FILS (tuyau ou socket) — le pont in-process du §2
  l'évite entièrement sur ART.

## Limites honnêtes

- `forgeLsp/workspace/changed` (modèle remplacé) ne traverse pas un
  client LSP standard : le pont l'enveloppe, la notification se tait. Un
  hôte qui la veut l'entend en branchant `LspServerFactory.connect*`
  (le lanceur maison, canal forge typé).
- L'étage 2 Kotlin (K2) ne vit pas dans le pont in-process par défaut :
  l'étage 1 sert complétion, diagnostics sûrs, hover, navigation,
  renommage, correctifs (ADR 0011).
- Le modèle EN LIGNE arrive fraîcheur `UNKNOWN` (le client possède le
  cycle de vie) — `forgeLsp/workspace/status` le dit honnêtement.
