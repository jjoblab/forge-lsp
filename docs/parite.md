# Matrice de parité avec `code-lsp`

> Une ligne par fonctionnalité × langage. « Spéc. » = le test (ou la suite)
> de `code-lsp` qui la définit — repris et adapté aux paquets de forge-lsp.
> « État » : `à porter` / `porté` (tests verts) / `amélioré` (au-delà de la
> parité) / `abandonné` (avec la raison — jamais silencieusement).
> La CI complète cette table au fil des lots ; elle est publiée dans le
> rapport final (L11).

## Java (`engine-java` ← `lsp-java/moteur`)

| Fonctionnalité | Priorité (§7.1) | Spéc. code-lsp | État |
|---|---|---|---|
| initialize / shutdown, cycle de vie | P0 | à recenser au portage | à porter |
| Synchronisation de documents (incrémentale) | P0 | à recenser | à porter |
| Diagnostics (ECJ complet, sévérités) | P0 | à recenser | à porter |
| Complétion | P0 | à recenser | à porter |
| Hover, signature help | P0 | à recenser | à porter |
| definition / declaration / typeDefinition | P0 | à recenser | à porter |
| references / documentSymbol / workspaceSymbol | P0 | à recenser | à porter |
| rename, code actions, imports | P1 | à recenser | à porter |
| semantic tokens, inlay hints, folding | P1 | à recenser | à porter |
| Index persistant des dépendances | P0 | à recenser | à porter |
| Classes Android (R, BuildConfig, ViewBinding) | P0 | à recenser | à porter |

## Kotlin (`engine-kotlin` ← `lsp-kotlin/moteur`, étage 1)

| Fonctionnalité | Priorité | Spéc. code-lsp | État |
|---|---|---|---|
| Grammaire vendorée (analyse tolérante) | P0 | à recenser | à porter |
| Résolveur étage 1 (symboles, types sûrs) | P0 | à recenser | à porter |
| Diagnostics SÛRS seuls (rien d'inventé) | P0 | à recenser | à porter |
| Complétion, hover, navigation | P0 | à recenser | à porter |
| Métadonnées Kotlin du classpath (kotlinx-metadata-jvm) | P1 | à recenser | à porter |
| Compose ( @Composable, lambdas à receveur) | P1 | à recenser | à porter |
| Cross-language Kotlin ↔ Java (index commun) | P1 | à recenser | à porter |

## XML (`engine-xml` ← `lsp-xml/moteur`)

| Fonctionnalité | Priorité | Spéc. code-lsp | État |
|---|---|---|---|
| XML générique : analyse tolérante, complétion, formatage | P0 | à recenser | à porter |
| Schémas XSD/DTD, validation | P1 | à recenser | à porter |
| Android : layouts, values (styles/couleurs/chaînes) | P0 | à recenser | à porter |
| Android : manifeste, navigation, drawable, menu | P1 | à recenser | à porter |
| Références `@id/`, `@string/`, `@style/`, `?attr/` | P0 | à recenser | à porter |
| Renommage d'une ressource sur tous les fichiers | P2 | à recenser | à porter |
| Liens vers les classes de vues personnalisées | P1 | à recenser | à porter |

## Socle (`lsp-core`)

| Fonctionnalité | Priorité | Spéc. code-lsp | État |
|---|---|---|---|
| Transport stdio / socket, framing Content-Length | P0 | à recenser | à porter |
| UTF-16 conforme, versions de documents | P0 | à recenser | à porter |
| Annulation coopérative, priorités, debouncing | P0 | à recenser | à porter |
| Système de fichiers virtuel (jars, jrt:, android.jar) | P0 | à recenser | à porter |
| Budget mémoire, éviction LRU, mode basse mémoire | P0 | à recenser | à porter |

---

Le recensement exact des suites de tests (le chiffre « 890/690/283 » du
README de code-lsp, suite par suite) se fait au moment du portage de chaque
lot moteur — chaque ligne reprend alors le nom de la suite source et le
nom de la suite portée.
