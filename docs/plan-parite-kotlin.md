# Plan de parité Kotlin — le serveur contre la référence de l'atelier

> Le plan issu de l'analyse en profondeur du **serveur Kotlin de CodeAssist**
> (dépôt `tyron12233/CodeAssist`, clone du 2026-12-11, branche `main` —
> modules `lang/lang-kotlin`, `lang/language-api`, `app/ide-ui-editor`) :
> les fonctionnalités vérifiées UNE PAR UNE contre notre `engine-kotlin`
> (+ `engine-kotlin-k2`, `server-kotlin`, `lsp-core`), le déclenchement du
> popup comparé à celui de **Pigma**, et les chantiers qui en découlent.
>
> **Règle de citation** : CodeAssist est nommé ICI SEULEMENT — jamais dans
> le code, les commentaires de code, les messages de commit ou les
> identifiants (exigence du propriétaire). Dans le code, la formule est
> « la référence de l'atelier » ou rien.
>
> Objectif : **faire mieux que la référence**, pas la copier. Son approche
> (le compilateur comme ANALYSEUR SYNTAXIQUE SEUL, tout le reste maison
> sur un DOM neutre) est aujourd'hui supérieure à la nôtre sur la profondeur
> sémantique — nous la dépasserons en gardant nos trois avantages
> structurels (§4) et en comblant les écarts (§5).

---

## 1. La méthode

Chaque fonctionnalité de la référence a été localisée dans son code (le
document `docs/kotlin-completion.md` du dépôt dit vrai — vérifié sur le
source), puis confrontée à notre implémentation : le moteur
(`engine-kotlin`, 114 fichiers), l'oracle (`engine-kotlin-k2`), le serveur
(`server-kotlin`/`lsp-core`), l'hôte Pigma (`Pigma/editor`, `LspEditor`).
Les tests actuels passent tous (moteur, oracle, serveur — 0.1.5 en
travaux, non encore publié).

Ce que la référence appelle « serveur » n'est PAS un serveur LSP : c'est
un backend in-process (`LanguageBackend` → `SourceAnalyzer` + contributeurs
de complétion). La comparaison se fait donc au niveau des FONCTIONNALITÉS
(et de leur qualité), pas du protocole — notre architecture LSP est un
AVANTAGE (§4), mais elle ne rachète pas un moteur moins profond.

---

## 2. La grille de parité — fonctionnalité par fonctionnalité

Légende : ✅ parité au moins égale · 🟡 partiel (écart réel) · ❌ absent.

### 2.1 Complétion

| Fonctionnalité | Référence | Nous | Verdict |
|---|---|---|---|
| Membres après `.`/`?.` (récepteur typé) | résolution + chaîne supertypes | `CompletionMembers` + `proposalsMembersDetaillees` | ✅ |
| Extensions de la stdlib sur le récepteur | index `kotlin.callables` disque, préfixe poussé | `IndexCallablesKotlin` (`extensionsOn`) | 🟡 même service, mais PAS de filtre par préfixe AVANT l'index (§5-D2) |
| Noms de portée / types visibles | scope + index | `CompletionNames` | ✅ |
| Position de TYPE (TYPE_REFERENCE distincte) | contexte dédié | NOUS : retombe sur NOM | 🟡 |
| Import (`import a.b.|`) | IMPORT | `IMPORT` | ✅ |
| Paquets (PACKAGE_REFERENCE) | contexte dédié | confondu avec IMPORT | 🟡 |
| Infix (à un opérateur binaire) | contexte dédié | ❌ | ❌ |
| Arguments nommés (`appel(|`) | oui | `ARGUMENTS_NOMMES` (fiche 043) | ✅ |
| Constantes d'enum (branche `when`) | CASE_LABEL | `CONSTANTES_ENUM` (fiche 043) | ✅ |
| Attributs d'annotation | ANNOTATION | `ATTRIBUTES_ANNOTATION` (fiche 043) | ✅ |
| Stub de surcharge (`override fun \|`) | oui (avec corps `TODO()`) | `OVERRIDE` (ADR 0126) | ✅ |
| Type attendu (`true/false`, constante enum) + REMONTÉE au rangement | ExpectedTypeWeigher en tête | CONSTANTES_ENUM propose, mais le RANGEMENT n'exploite pas le type attendu | 🟡 (chantier C) |
| Mots-clés/modificateurs PAR POSITION (grammaire) | `KotlinKeywords` : jeux par `Place`, sondés sur le VRAI parseur | mots-clés dans le régime NOM, non positionnels | 🟡 (chantier D) |
| Modèles vivants (live templates) | oui | ❌ | ❌ |
| Postfixes (`expr.if`, `.let`) | `KotlinPostfixTemplates` | POSTFIXES + POSTFIXES_CONTROL (chantiers C/I) | ✅ |
| Accès catalogue `libs.` dans `.kts` | — (ils n'ont pas Gradle) | `AccesCatalog` (ADR 0130) | ✅ NOUS |
| Contexte Compose (`@Composable` boosté) | ContextBoostWeigher + diagnostic | ❌ | ❌ (chantier H2) |

### 2.2 Rangement (ranking) — le plus grand écart de COMPLÉTION

Notre chaîne (ADR 0113) : dominance du préfixe → nature → longueur →
alphabétique → statistiques OPT-IN. La référence en compte NEUF
`CompletionWeigher`, par ordre :

1. type attendu (le levier principal) — **nous : absent** ;
2. qualité de correspondance (exact > préfixe casse > préfixe > hump) —
   nous : `MappingGraduatedKotlin` ✅ ;
3. boost de contexte (Compose) — **absent** ;
4. statistiques d'acceptation (ln-comprimées) — nous : opt-in, non
   alimenté par l'hôte Pigma ;
5. usage du PROJET sur ce récepteur (`view.setVisibility`) — **absent** ;
6. popularité par récepteur (table embarquée `MemberPopularity`) —
   **absent** ;
7. **poids d'appelable** : membre propre < extension du projet < extension
   de bibliothèque < fonction de portée universelle < méthode `Any` —
   **absent** ;
8. **distance récepteur** : le membre déclaré par SA classe avant celui
   du superclass — **absent** (notre LinkedHashMap de collecte garde
   l'ordre de rencontre, mais la chaîne de rangement le détruit) ;
9. déjà en portée (pas d'import à ajouter) — nous : l'import voyage
   (`fqcnImport`) mais n'influence pas le rang.

**Chantier C : les quatre dimensions manquantes les plus rentables**
(type attendu, poids d'appelable, distance récepteur, en-portée).

### 2.3 Diagnostics

La référence : **267 codes `kt.*`** (`KotlinDiagnosticCodes`, 567 lignes),
exécutés par `IncrementalSemanticAnalysis` — mémoïsation PAR DÉCLARATION,
ré-ancrage des non-touchées, recul honnête en « mode muet » (index en
construction). Nous : **13 codes** (`DiagnosticsSemantic` +
`DiagnosticsTyping` + `DiagnosticsImports` + `DiagnosticsElargis`),
passe COMPLÈTE à chaque requête.

| Famille | Référence | Nous |
|---|---|---|
| Syntaxe/résolution | `kt.unresolved`, `kt.typeMismatch`, `kt.argumentCount`, `kt.overloadAmbiguity`, `kt.cannotInferType`, … | `kt.unresolved`, `kt.typeMismatch`, `kt.argumentCount` ✅ (le noyau) |
| Nullabilité | `kt.unsafeNullable`, `kt.redundantNotNull`, `kt.redundantSafeCall`, `kt.uselessElvis`, `kt.senselessComparison` | `kt.unsafeNullable` SEUL 🟡 |
| Flux de contrôle | `kt.missingReturn`, `kt.unreachable`, `kt.uninitializedVariable`, `kt.whenExhaustive`, `kt.breakOrContinueOutsideLoop`, … | `kt.missingReturn`, `kt.unreachable`, `kt.whenNonExhaustif` 🟡 |
| Déclarations/modificateurs | `kt.conflictingDeclaration`, `kt.conflictingImport`, `kt.valReassign`, `kt.lateinit`, `kt.constMisuse`, … | `kt.valReassign`, `kt.conflictingImport` 🟡 |
| Inutilisé (warnings) | `kt.unusedImport`, `kt.unusedLocal`, `kt.unusedPrivate`, `kt.unusedParameter`, `kt.varCouldBeVal` | `kt.unusedImport` SEUL 🟡 |
| Héritage/surcharge | `kt.abstractNotImplemented` (+3 variantes K2), `kt.nothingToOverride`, `kt.overrideRequired`, `kt.overridingFinal`, `kt.overrideReturnType`, … | `MembersManquants` (le quickfix existe) mais le DIAGNOSTIC ? 🟡 |
| Génériques/variance | `kt.typeArgumentCount`, `kt.upperBoundViolated`, `kt.varianceConflict`, … | ❌ |
| Redondances/style | `kt.uselessCast`, `kt.castNeverSucceeds`, `kt.uselessIsCheck`, `kt.usePropertyAccess`, `kt.nameShadowing`, … | ❌ (sauf conversions littéral au quickfix) |
| Compose/suspend | `kt.composableInvocation`, `kt.suspendContext`, `kt.previewNotComposable` | `kt.suspendHorsContexte` SEUL 🟡 |
| Smart casts | `KotlinResolver.smartCastTypeAt` (5 formes, positionnels) + `KotlinNullFlow`/`KotlinVarNullFlow` (CFG pour les `var` locaux) | ❌ |
| Oracle compilateur | **AUCUN** (leur modèle peut diverger du compilateur — assumé) | étage 2 K2 en sous-processus (ADR 0011) ✅ NOUS |

**Chantier B : rattraper les familles à fort rendement** (§5-B), puis
**Chantier G : l'incrémental par déclaration**.

### 2.4 Correctifs rapides (quickfixes)

Référence (`KotlinQuickFixes`, 18 codes servis + import + branches `when` +
membres) : retirer import/local/privé/paramètre inutile, `var`↔`val`,
retirer `?.`/`!!`/cast/elvis/projection/accolades de gabarit, accès
propriété, appel sûr, ajouter/retirer `override`, branches manquantes,
import (y compris TYPE IMBRIQUÉ par son nom simple + opérateurs de
délégation `getValue`/`setValue`), implémenter les membres.

Nous : import avec candidats, colis de dépendance (`quickfix.dependency`,
absent chez eux), organiser les imports, extraire variable/fonction,
inline variable, réécriture mutabilité, membres manquants, accès non sûr
(3 formes), conversion de littéral. **Parité large ✅** ; manquent :
retirer les redondances (à créer AVEC les diagnostics du chantier B),
import de type imbriqué, `when` exhaustif.

### 2.5 Navigation, survol, présentation

| Fonctionnalité | Référence | Nous |
|---|---|---|
| Définition / implémentations | ✅ (+ gouttière héritiers) | ✅ definition/typeDefinition/implementation |
| Références + renommage | Find Usages/Rename (surcharges distinguées, overrides ensemble, Java↔Kotlin) | ✅ references + rename + prepare (KH?) |
| Survol + KDoc | ✅ | ✅ (fiche classpath comprise) |
| Aide à la signature | ✅ | ✅ (`AideSignatureKotlin`) |
| Plis | ✅ | ✅ |
| Inlay hints | ✅ | ✅ (annoncé) |
| Coloration sémantique | ✅ (types au courant) | ✅ V-I2 (annoncée) |
| Hiérarchies d'appels/types | ✅ (UI) | ✅ annoncées (V-I2) |
| Structure vue / sticky scroll | ✅ | documentSymbol ✅ ; sticky scroll = hôte |
| Formatage | ré-indentation | ✅ formatage borné + à la frappe + plage |

Le protocole n'est pas en retard : c'est la PROFONDEUR du moteur (§2.2,
§2.3) qui l'est.

### 2.6 Performances du moteur

| Dimension | Référence | Nous |
|---|---|---|
| Parsing | grammaire officielle vendorée, CORPS PARESSEUX (un corps se parse à la première visite), REPARSE INCRÉMENTAL (le corps changé seul + mémoïsation des derniers reparse) | grammaire vendorée (même origine) mais **ré-analyse COMPLÈTE à chaque mutation** ❌ |
| Diagnostics | mémoïsation PAR DÉCLARATION + ré-ancrage | passe complète ❌ |
| Index classpath | disque, préfixe-poussé, `ext:<receveur> <préfixe>` DEUX dimensions filtrées, rien de résident | `IndexCallablesKotlin` disque ✅ mais requêtes par receveur PUIS filtrage du préfixe en mémoire 🟡 |
| Fil d'exécution | UNE file sérialisée du moteur, mémoïsation par instantané partagée entre passes | ordonnanceur priorisé (ADR 0005) ✅ NOUS (SAISIE > DIAGNOSTICS > INDEX + annulation coopérative) |

---

## 3. Le popup — déclenchement comparé (Pigma vs la référence)

### 3.1 La référence (éditeur `app/ide-ui-editor`)

- **Classification du caractère frappé** (`completionKeystroke`) :
  `.` → **Réouverture** (nouvel ensemble serveur) ; `@` (Kotlin/Java) →
  **Réouverture** (annotations) ; caractère d'identifiant → **Extension**
  (rétrécissement LOCAL si possible) ; tout le reste → **Fermeture**.
- **Anti-rebond 110 ms** paramétrable (Réglages → Complétion) avant
  l'envoi de la requête auto.
- **Coalescence en vol** : une frappe qui étend LE MÊME jeton pendant
  qu'une requête vole ne re-questionne PAS — le résultat (ensemble de
  préfixe complet) est rétréci côté client.
- **Cache de session par jeton** (`CompletionSession`, ancre =
  `tokenStart`) : la liste ne cligne jamais ; le tampon de mots
  (complétion « hippie ») range TOUJOURS sous les candidats sémantiques ;
  5 paliers de qualité d'appariement (exact > exact-casse > préfixe >
  préfixe-casse > sous-séquence).
- **Le serveur décide du filtrage local** : `mayFilterLocally=false`
  (classement sensible au contexte) ou `isIncomplete=true` (liste
  tronquée) → l'éditeur RE-QUESTIONNE à chaque frappe au lieu de
  rétrécir.
- **Loquet de maintien** : la fenêtre reste montée à travers les trous
  d'une trame ; l'acceptation AVALE le re-déclenchement de sa propre
  édition (`suppressNext`).
- **Retour d'acceptation** : `completionAccepted` nourrit les
  statistiques de rangement.
- Ouverture au TAP dans un mot : non (frappe/déclencheur seul).

### 3.2 Pigma (notre éditeur — `EditorView` + `LspEditor`)

- Origines : **FRAPPE** (8 s d'inactivité), **TOUCHER** — le tap dans un
  mot ARME la carte (3,5 s), **DEMANDE** Ctrl+Espace (15 s) ; la
  minuterie d'inactivité se réveille à chaque interaction (rapport §9).
- Déclencheurs : `SUGGESTION_TRIGGERS = "."` SEUL — **pas de `@`** ;
  préfixe vide interrogé SEULEMENT après un point ; `:` (espaces de noms
  XML) traité par `wordStartAt`… côté Kotlin, `@` ne rouvre pas.
- **AUCUN anti-rebond** : `updateSuggestions()` vit DANS LA TRAME DE
  DESSIN (`drawAnalysisAndCards` — le rapport P0-4 le dit : « devraient
  partir des événements »). Le garde-fou est dans le FOURNISSEUR
  (`LspEditor`) : il ne re-questionne que si l'ANCRE (ligne:début de mot)
  ou le PRÉFIXE a changé ; un préfixe qui s'ÉTEND garde l'ancien cache
  pendant que la réponse vole (« la carte ne meurt jamais à la frappe »).
- Le filtrage local est TOUJOURS fait (pas de drapeau `mayFilterLocally`
  côté serveur pour s'y opposer) ; plafond d'affichage 300 rangées ;
  l'ordre du serveur (sortText) prime.
- La documentation du candidat CHOISI part à `completionItem/resolve`
  (une seule demande en vol) ; l'acceptation passe par l'hôte
  (`acceptCompletion`), les éditions additionnelles d'import sont
  appliquées.

### 3.3 Le verdict popup

Côté DÉCLENCHEMENT, Pigma est déjà proche de la référence (carte vivante,
rétrécissement local, ancre de mot) — il manque, par ordre de gêne :

1. **`@` n'est pas un déclencheur** : après `@` en Kotlin, aucune
   proposition d'annotation ne naît (la référence ouvre l'ensemble des
   annotations) ;
2. **pas d'anti-rebond ni de coalescence en vol côté éditeur** : la
   première requête part immédiatement (bien), mais chaque changement de
   préfixe rouvre une requête — sur un serveur lent, elles s'empilent ;
   le garde `anchor.equals(completionAnchor)` n'annule PAS la précédente ;
3. **le serveur ne dit PAS quand la liste est tronquée**
   (`isIncomplete=false` en dur — bug LSP réel, chantier A) : un client
   générique (VSCode) rétrécit à tort une liste plafonnée à 120 ;
4. **pas de retour d'acceptation** vers les statistiques de rangement.

Côté serveur, nos `triggerCharacters` = `.` et `(` — il manque `@` (et le
consommateur Pigma ne les lit pas encore).

---

## 4. Ce que NOUS faisons mieux — les avantages à préserver

1. **Un VRAI serveur LSP** : transports stdio/socket/tuyau, UTF-16,
   annulation coopérative `$/cancelRequest`, progression `$/progress`,
   reprise après crash, distributions JVM + packs ART (d8, min-api 26).
   La référence est un backend in-process, captif de SON IDE ; notre
   moteur sert Pigma, VSCode, Neovim, Helix, Emacs — et le pont
   in-process Pigma (L15) double la voie. **Aucun chantier ne doit
   affaiblir ça.**
2. **L'oracle K2** (étage 2, ADR 0011) : la fidélité au compilateur est
   MESURÉE, pas espérée. La référence ASSUME que son modèle peut
   diverger du compilateur (documenté) ; nous, le sous-processus K2
   tranche. Personne d'autre sur appareil n'a ça.
3. **Le modèle d'espace de travail Gradle ÉMIS** (Forge I-B + provider
   Gradle L7) : la référence NE FAIT PAS TOURNER Gradle (lecture des
   scripts, plugins jamais exécutés — leur README le dit) ; nous
   résolvons le VRAI classpath, multi-modules, variantes.
4. **Le colis de dépendance** (`quickfix.dependency`, L16) : l'import
   introuvable PROPOSE l'artefact — la référence ne le fait pas (elle
   ne télécharge pas).
5. Le catalogue `libs.` dans les `.kts`, la garde d'architecture
   (`checkArchitecture`), l'ordre de priorité SAISIE > DIAGNOSTICS >
   INDEX.

---

## 5. Les chantiers — par ordre de rentabilité

Chaque chantier : le POURQUOI, le OÙ, les CRITÈRES D'ACCEPTATION (des
tests, comme toujours dans ce dépôt). Aucune citation de la référence
dans le code.

### Chantier A — L'honnêteté de la complétion LSP (CRITIQUE, petit)

Le bug : `ServiceDocumentsKotlin.completion` écrit `setIsIncomplete(false)`
EN DUR alors que la réponse est plafonnée à 120 (`LIMIT_DISPLAY`) avec un
`totalAvailable` qui peut être 5000. Un client LSP générique croit la
liste complète et rétrécit localement : des candidats disparaissent
silencieusement.

- **A1** `isIncomplete = response.tronquee` (le serveur dit la vérité) ;
  le pont Pigma n'en dépend pas (il re-questionne par ancre/préfixe).
- **A2** `triggerCharacters` : ajouter `@` (Kotlin : ouverture
  d'annotations) à `.`/`(`.
- **A3** le genre de contexte voyage au `data` de l'item (optionnel,
  diagnostic côté hôte) — non, restons minimal : A1+A2.

Acceptation : test du protocole (le `CompletionList.isIncomplete` est
vrai quand `totalAvailable > items.size`, faux sinon ; les
`triggerCharacters` annoncés contiennent `.`/`(`/`@`) ; le corpus de parité
re-signé si un digeste bouge.

### Chantier B — Le catalogue de diagnostics, famille par famille (CRITIQUE, gros)

Le plus grand écart VISIBLE. Ordre des familles par rendement (les
warnings « inutilisé/redondant » sont ce qu'un utilisateur voit à chaque
frappe) :

- **B1 nullabilité/redondance** : `kt.redundantNotNull` (un `!!` sur un
  type non nullable prouvé), `kt.redundantSafeCall` (`?.` sur non
  nullable), `kt.uselessElvis` (`?:` sur non nullable). Le moteur a déjà
  `kt.unsafeNullable` et la preuve de non-nullabilité sous-jacente
  (DiagnosticsTyping) : les trois sont le MIROIR de la même preuve.
- **B2 inutilisé** : `kt.unusedLocal`, `kt.unusedParameter` (lambda),
  `kt.unusedPrivate` — le scan des noms déclarés existe déjà
  (`collectNamesDeclares`, DiagnosticsSemantic), il faut la marche des
  usages du fichier.
- **B3 override/héritage** : `kt.nothingToOverride` (le `override` ne
  trouve rien), `kt.overrideRequired` (l'abstract non implémenté, sans
  le quickfix pour l'instant), en lisant la clôture d'héritage
  (`ClotureInheritance`) déjà là.
- **B4 flux de contrôle** : `kt.uninitializedVariable`, 
  `kt.breakOrContinueOutsideLoop`, `kt.whenExhaustif` existe
  (renommage `whenNonExhaustif` → garder notre nom) — ajouter les deux
  premiers.
- **B5 génériques** : `kt.typeArgumentCount` (arité des arguments de
  type) — la preuve de généricité existe (TypingBound).

Acceptation : pour CHAQUE code — un test positif (le code naît à la
bonne plage), un test négatif (le code SE TAIT sur la forme valide —
la discipline « jamais de faux positif » du dépôt), le KDoc de la
famille, l'annonce éventuelle côté serveur si un genre de quickfix
l'accompagne. Puis les CORRECTIFS texte qui vont avec (retirer le
`!!`/`?.`/`?:` redondant = `QuickfixesText`).

### Chantier C — Le rangement : quatre dimensions (CRITIQUE, moyen)

La chaîne actuelle (préfixe → nature → longueur → alphabétique → stats)
ignore la PROVENANCE et le TYPE ATTENDU. Ajouter, dans l'ordre des
dimensions APRÈS la nature :

- **C1 poids d'appelable** : membre propre (0) < extension du projet (1)
  < extension de bibliothèque (2) < portée universelle/`Any` (3). La
  collecte (`proposalsMembersDetaillees`, `CompletionMembers`) SAIT la
  provenance au moment du `place()` — il faut la PORTER jusque la
  proposition.
- **C2 distance récepteur** : profondeur du supertype qui déclare (le
  membre de SA classe avant celui du parent) — la clôture a l'ordre.
- **C3 en-portée** : le candidat dont l'acceptation n'ajoute AUCUN import
  (`fqcnImport == null` ou déjà importé) devant celui qui en ajoute un.
- **C4 type attendu** : à la position d'affectation/argument, le candidat
  dont le type convient remonte (le moteur type le membre — `detail` le
  dit déjà textuellement ; une première version peut comparer le TYPE
  ÉCRIT du récepteur de l'assignation).

Acceptation : le banc de qualité du rangement (ADR 0113/0119 — le harnais
existe) : chaque dimension ajoute des CAS où elle RENVERSE l'ordre de
façon mesurable, sans régresser les golden existants (re-signature
assumée si le classement s'améliore — c'est le but).

### Chantier D — Les mots-clés par position (moyen, petit)

La référence propose `fun`, `val`, `class`… UNIQUEMENT où la grammaire
les admet (jeux par position sondés sur le vrai parseur — déclaration,
membre, expression, paramètre…). Nous : régime NOM uniforme. Construire
la table des positions sur NOTRE arbre vendoré (fiche 013 : l'arbre dit
la position — membre de classe, racine, expression), et proposer les
mots-clés correspondants avec l'anti-rebond visuel du préfixe.

Acceptation : à la racine d'un `.kt`, `cl|` ne propose PAS `class` si le
préfixe est cassé (réciproquement dans un corps de fonction, `ret|`
propose `return`) — tests par position.

### Chantier E — Le parsing incrémental (CRITIQUE, gros)

Aujourd'hui CHAQUE didChange ré-analyse le fichier entier. La référence :
corps paresseux (un corps ne se parse qu'à la première visite) + reparse
du corps changé seul + mémoïsation des derniers reparse. Notre parseur
vendoré (KMP, même origine qu'eux) produit des arbres immuables — le
même plan est possible :

- **E1** la FAÇADE KtFile retient les CORPS non parcourus (parse
  paresseux à la demande) ;
- **E2** reparse : si l'édition reste DANS UN SEUL corps, seul ce corps
  est ré-analysé et le reste de l'arbre est REPORTÉ ;
- **E3** mémoïsation des deux derniers reparse (diagnostics + complétion
  retombent sur le même).

Acceptation : sur un corpus de gros fichiers (les nôtres), latence de
didChange mesurée AVANT/APRÈS au banc (le dépôt a un banc de
performances : `docs/performances.md`), aucune régression des golden de
parité (le DIGESTE structurel doit rester IDENTIQUE — c'est la preuve
que l'incrémental ne change pas l'arbre rendu).

### Chantier F — Le popup Pigma : `@`, anti-rebond, coalescence (hôte, petit)

Côté `Pigma/editor` (le dépôt Pigma est à nous) :

- **F1** `SUGGESTION_TRIGGERS` ajoute `@` (le préfixe vide après `@`
  interroge le serveur — le chantier A2 annonce le déclencheur côté LSP) ;
- **F2** anti-rebond ~110 ms + ANNULATION de la requête en vol quand le
  préfixe change (la coalescence de la référence) ;
- **F3** `updateSuggestions` sort de la TRAME de dessin (le rapport P0-4
  le demande) : appelé par les événements (texte, curseur) et par
  l'arrivée des réponses serveur.

Acceptation (dépôt Pigma) : harnais de frappe simulée — `@` ouvre la
carte, une rafale de 5 caractères en 100 ms ne fait qu'UNE requête en
vol à la fois.

### Chantier G — Les diagnostics incrémentaux par déclaration (gros)

Mémoïsation par déclaration dans DiagnosticsSemantic : une édition ne
re-vérifie que les déclarations TOUCHÉES, les autres sont ré-ancrées.
C'est le multiplicateur du chantier B (sans lui, 30 codes nouveaux
coûtent sur chaque frappe).

Acceptation : sur le banc de latence, une frappe dans UN corps ne
re-parcourt pas les autres déclarations (compteur de visites testé).

### Chantier H — Le reste, par valeur

- **H1** smart casts positionnels (`is` dans `if`/`when`/`&&`/garde) +
  rétrécissement de null-flow (les `val` d'abord) — nourrit la
  complétion membre ET les diagnostics null-family en même temps ;
- **H2** contexte Compose : boost de rangement + `kt.composableInvocation` ;
- **H3** complétion INFIXE à un opérateur binaire ;
- **H4** TYPE_REFERENCE comme genre à part (pas de `val x: Str|` → que
  des types) ;
- **H5** modèles vivants (live templates) `fun`, `main`, `ifn`… ;
- **H6** l'index des extensions : pousser le PRÉFIXE dans la requête
  disque (`ext:<receveur> <préfixe>`) au lieu de filtrer après ;
- **H7** import de TYPE IMBRIQUÉ par nom simple dans le quickfix.

### Ce que nous ne ferons PAS (assumé)

- Recopier les 267 codes : le K2 oracle couvre le vérifié-complet ; nous
  visons les familles que l'ÉDITEUR doit dire VITE, à la frappe.
- Un backend in-process captif : notre LSP + pont in-process Pigma
  couvrent mieux.

---

## 6. Chantiers démarrés dans cette session

Ce plan en main, la session ouvre les chantiers par l'ordre §5 :

1. **Chantier A** (isIncomplete + `@` dans les déclencheurs) — petit,
   chirurgical, corrige un mensonge du protocole ;
2. **Chantier B1** (nullabilité : `kt.redundantNotNull`,
   `kt.redundantSafeCall`, `kt.uselessElvis`) + leurs correctifs texte —
   le rendement visible immédiat ;
3. **Chantier C1+C2** (poids d'appelable + distance récepteur) — le
   rangement qui fait « la complétion se sent juste ».

Chaque chantier suit la discipline du dépôt : preuve par test, corpus
de parité re-signé, `checkArchitecture` vert, journal (JOURNAL.md) et
version.

## 7. La suite — Java et XML

Après EXÉCUTION COMPLÈTE des chantiers ci-dessus (A, B, C au minimum,
D-G selon le temps), DEUX analyses de même forme suivront — `engine-java`
(le miroir JDT/ecj face à la référence `lang/lang-jdt`) et `engine-xml`
(le XML Android face à `lang/lang-xml`), chacune avec sa grille de
parité, son verdict popup (le XML a SES déclencheurs : `:@?+/.-|`) et
ses chantiers. Ce plan est donc le PREMIER des trois.

---

*Établi le 2026-12-11. Sources : dépôt de la référence (clone du jour),
forge-lsp (main + travaux 0.1.5 en cours), Pigma (v1.4.x), joide v1.16.0.*
