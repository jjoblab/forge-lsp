# Branche `maven` — le dépôt Maven de forge-lsp

Cette branche n'est **pas du code source** : c'est un dépôt Maven servi en
lecture anonyme par GitHub (`raw.githubusercontent.com`), pour que l'hôte
unique — **joide**, l'IDE Android — construise sans cloner ni publier
forge-lsp localement (le précédent du dépôt frère forge).

- Artefacts servis : `jo.forge.lsp:{workspace-model, provider-api,
  provider-static, provider-file, lsp-core, server-common, engine-java,
  engine-kotlin, engine-xml}` — les BIBLIOTHÈQUES que l'hôte assemble
  lui-même (ADR 0013). **0.3.0** : 12/12/2026.
- ecj-art (`jo.forge:ecj-art:3.40.0-1`) est SERVI ICI : la branche maven
  de forge-lsp embarque le binaire (recopié de la branche maven du dépôt
  forge — code-lsp n'est plus maintenue, l'ère JitPack com.github.* prend
  fin) ; compileOnly côté moteur, l'hôte le résout AU MÊME endroit que les
  bibliothèques.
- EXCLUS : les server-* (distributions assemblées, pas des bibliothèques),
  engine-kotlin-k2 (55 Mo de compilateur — l'hôte provisionne l'étage 2),
  provider-gradle (bureau), testing (harnais).
- Régénérer : `tools/publier-maven.sh` depuis le main de forge-lsp.

## Consommer depuis Gradle

```kotlin
repositories {
    maven(url = "https://raw.githubusercontent.com/jjoblab/forge-lsp/maven/") {
        content { includeGroup("jo.forge.lsp") }
    }
}
dependencies {
    implementation("jo.forge.lsp:lsp-core:0.3.0")
    implementation("jo.forge.lsp:server-common:0.3.0")   // tire les providers transitivement
    implementation("jo.forge.lsp:engine-java:0.3.0")
    implementation("jo.forge.lsp:engine-kotlin:0.3.0")
    implementation("jo.forge.lsp:engine-xml:0.3.0")
}
```
