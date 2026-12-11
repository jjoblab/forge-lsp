# Plan de parité Java — le moteur contre la référence de l'atelier

> Le plan issu de l'analyse en profondeur du **serveur Java de CodeAssist**
> (dépôt `tyron12233/CodeAssist`, clone du 2026-12-11, branche `main` —
> modules `lang/lang-java` (le backend d'éditeur « java-psi »),
> `lang/lang-jdt` (ECJ, relégué au build), `lang/language-api`,
> `app/ide-core`) : les fonctionnalités vérifiées UNE PAR UNE contre notre
> `engine-java` (+ `server-java`, `lsp-core`), et les chantiers qui en
> découlent.
>
> **Règle de citation** : CodeAssist est nommé ICI SEULEMENT — jamais dans
> le code, les commentaires de code, les messages de commit ou les
> identifiants (exigence du propriétaire). Dans le code, la formule est
> « la référence de l'atelier » ou rien.
>
> **Différence structurelle d'avec le plan Kotlin** : la référence a
> DEUX moteurs Java. Le backend d'éditeur `lang-java` (14 000 lignes —
> parseur Java vendoré façon PSI + résolution maison) A REMPLACÉ le
> backend ECJ `lang-jdt` dans l'éditeur (le build compile toujours avec
> ECJ). Nous, nous SOMMES ECJ de bout en bout. L'analyse compare donc
> notre moteur à leur `lang-java` — en gardant à l'esprit ce qu'ils
> abandonnent en quittant ECJ (la famille inutilisé, la profondeur des
> génériques), nous l'avons déjà.
>
> Objectif : **faire mieux que la référence**, pas la copier. Leur pari
> (un moteur maison LÉGER sur un DOM neutre) achète la réactivité ; il
> paie en profondeur sémantique (génériques sautées, famille inutilisé
> abandonnée). Notre pari (ECJ, le compilateur qui construit Android)
> achète la vérité du compilateur ; nous la gardons en comblant le
> rangement et les gestes Android.

---

## 1. La méthode

Chaque fonctionnalité de la référence a été localisée dans son code
(module `lang-java` : 47 fichiers de production, 39 tests couvrant
complétion, résolution, indexes et diagnostics), puis confrontée à
notre implémentation : le moteur (`engine-java`, 118 fichiers Kotlin)
et son adaptateur LSP. Les suites actuelles passent (moteur, serveur).
La même grille que le plan Kotlin : ✅ parité au moins égale ·
🟡 partiel (écart réel) · ❌ absent.

---

## 2. La grille de parité — fonctionnalité par fonctionnalité

### 2.1 Complétion

La référence classifie par INSERTION DE MARQUEUR
(`IntellijIdeaRulezzz`) au caret dans une copie du buffer, re-parse
sous verrou PSI global, puis classifie la feuille au marqueur
(`JavaCompletion.fillVariants`). Nous : la même technique de marqueur
(`__codeide_completion__`) sur ECJ — avec réduction du foyer
(`SourceFocus`), budget d'horloge de 3 s et AUCUN verrou global.

| Fonctionnalité | Référence (lang-java) | Nous (engine-java) | Verdict |
|---|---|---|---|
| Membres après `.` (récepteur typé) | PSI + hiérarchie, `mostDerived` par clé effacée | `MEMBER` + bindings ECJ, hiérarchie complète | ✅ |
| Membres statiques après `Type.` | statiques + imbriqués statiques + littéral `class` | `MEMBER_STATIC` + sonde de binding mémoïsée | 🟡 (item `class`, imbriqués statiques non vérifiés) |
| Membres de TABLEAU (`arr.`) | `emitArrayMembers` : `length`, `clone()`, Object | aucun traitement dédié | ❌ (chantier H1) |
| Type attendu (le levier du classement) | `ExpectedTypeWeigher` en tête + sous-classes à `new` + chaînes à 1 saut | `ScorerCompatibilite` gradué (jamais caché) + chaînes à 2 sauts | ✅ NOUS (chaînes plus profondes) |
| Union des types attendus | non (un seul type) | `unionAttendus` (surcharges filtrées par arité, ≤ 6) | ✅ NOUS |
| Typedef Android (`@IntDef`) | rien | constantes typedef servies EN TÊTE + import statique | ✅ NOUS |
| Littéraux de ressource `@…Res` | rien | `LITERAL_RESOURCE` (21 annotations) | ✅ NOUS |
| Position de TYPE grammaticale | `TypeCtx` (extends/implements/throws/new/@) | `FilterGrammatical` (5 filtres) | ✅ |
| Nom de DÉCLARATION (suggestions) | suffixes camel-hump du type | `NAME_DECLARATION` (même forme) | ✅ |
| Labels de `switch` enum | `CASE_LABEL` | `CASE_LABEL` (+ repli par `.class`) | ✅ |
| Valeurs d'annotation enum | `ANNOTATION` | `VALUE_ANNOTATION` | ✅ |
| Import / paquet | référence qualifiée (pas de contexte dédié) | `IMPORT` / `REFERENCE_PKG` (règles d'or fiche 044) | ✅ NOUS |
| Mots-clés PAR POSITION | `Place` {TOP_LEVEL, MEMBER, CODE} + portes boucle/switch pour `break`/`continue` | `TOP_LEVEL` seul ; `NAME` uniforme ; `BODY_CLASS` sans mots-clés | ❌ (chantier C) |
| Sous-classes instanciables à `new` attendu | `subtypeSearch` (index dédié) | rien | ❌ (chantier E) |
| Chaînes `m1().m2()` | 1 saut, ≤ 8 | 2 sauts (ADR 0026 (b)) | ✅ NOUS |
| Modèles vivants | 38 clés dont `psf/psfi/psfs/prsf`, `logt/logd/logi/logw/loge/logm`, `Toast`, `soutm/soutp`, `lazy`, `toar`, `whilet`, `itli` | 16 clés (pas de famille `psf*`, pas d'Android `log*`/`Toast`) | 🟡 (chantier D) |
| Postfixes | 25 clés gardées par type (`field`, `not`, `else`, `instanceof`, `stream`, `forEach`…) | 13 clés gardées par type | 🟡 (chantier D) |
| Noms de paramètres des appels BINAIRES | sources attachées injectées (src.zip, -sources.jar) | binaires muets en inlay | 🟡 (chantier H2) |
| Camel humps + sous-chaîne | `EXACT > PREFIX > PREFIX_CI > HUMP > SUBSTRING` (≥ 3) | idem (`MappingGraduated`) | ✅ |
| Troncation honnête | cap 200 + `isIncomplete` | cap 120 + `totalDisponible` | ✅ |
| Auto-import à l'insertion | plan d'import trié | `additionalTextEdits` au resolve | ✅ |
| Data Binding (`*Binding`) | rien (classes synthétiques R/BuildConfig seules) | classes light `*Binding` + `BR` | ✅ NOUS |
| Classpath du projet | ne fait pas tourner Gradle | provider-gradle + dérivateur tolérant | ✅ NOUS |

Le constat central de la complétion : **le rangement des membres** (§2.2)
est notre plus grand écart — les peseurs que le plan Kotlin a ajoutés
(§5-C du plan précédent) ne sont PAS portés au moteur Java.

### 2.2 Rangement — le même écart que le plan Kotlin avant son chantier C

La référence en compte **11 peseurs standard + 2 plateforme**, par
ordre : `itemTier` (100), `expectedType` (200), `matchGrade` (220),
`contextBoost` (240), `stats` (260), `projectUsage` (270), `popularity`
(280 — table embarquée de ~180 chaînes de récepteurs Android/JDK),
`callableWeight` (300 : membre propre 0 < hérité 2 < Object 4),
`receiverDistance` (310), `notImported` (320), `kind` (340),
`deprecated` (360), `sortPriority` (1000).

Nous : **6 peseurs** — correspondance, compatibilité, nature, longueur,
alphabétique, statistiques (opt-in). Aucun poids d'appelable, aucune
distance au récepteur, aucun déprécié, aucune popularité, aucun
en-portée : le classement des membres vit de l'ordre de collecte de la
hiérarchie — ordre que la chaîne détruit. C'est le chantier A.

### 2.3 Diagnostics

La référence : **24 codes maison** (`java.syntax`, unresolved,
`java.typeMismatch`, `java.returnValue`, `java.missingReturn`,
`java.unreachable`, `java.unhandledException`,
`java.finalReassignment`, `java.abstractNotImplemented`,
`java.invalidOverride`, `java.duplicateMember`, `java.illegalMember`,
`java.notInitialized`, `java.abstractInstantiation`,
`java.staticContext`, `java.illegalJump`, `java.cannotInferVar`,
`java.cyclicInheritance`, `java.cannotApply`, `java.badOperand`,
`java.languageLevel`, `android.newApi`, `java.newJdkApi`,
`android.missingPermission`) — passe sémantique MAISON sur PSI avec
portes anti-faux-positifs : les types GÉNÉRIQUES sont sautés
(`isCheckable`), les poly-expressions sautées, et la famille INUTILISÉ
est abandonnée (les codes ecJ du vieux backend ne sont plus émis).

| Dimension | Référence (lang-java) | Nous (engine-java) | Verdict |
|---|---|---|---|
| Noyau syntaxe/résolution | `java.syntax` + unresolved | ECJ — la totalité du compilateur | ✅ NOUS |
| Types/affectations | sauf génériques (portes) | ECJ : inférence complète, génériques, autoboxing | ✅ NOUS |
| Flux de contrôle | unreachable, missingReturn, notInitialized | ECJ natif (toutes les règles) | ✅ |
| Exceptions checked | unhandledException | ECJ + correctifs throws/try | ✅ |
| Final/déclarations | finalReassignment, duplicateMember, invalidOverride | ECJ natif | ✅ |
| Inutilisé | abandonnée | unusedImport/unusedLocal/unusedPrivateMethod/Field/Type | ✅ NOUS |
| Génériques/variance | sautée (portes) | ECJ : tout le JLS | ✅ NOUS |
| Inspections IDE | rien côté éditeur | 8 inspections pilotées (RedundantCast, StringEquality, FormatString…) | ✅ NOUS |
| Lint Android | NewApi + gardes SDK_INT/@RequiresApi ; MissingPermission | ControlNewApi (+InlinedApi, ObsoleteSdkInt) ; PAS de MissingPermission | 🟡 (chantier F) |
| Niveau de langage | `java.languageLevel` (21 features) | compliance ECJ natif | ✅ |
| Incrémental | mémo lazy PAR PARSE ; reparse complet assumé (`reusedSubtrees = 0`) | mémo par empreintes disque + diagnoseFast par fenêtre + passe prioritaire zone visible | ✅ NOUS |
| Messages API | « Added in API N » + alternatives | survol riche + origine | 🟡 |

Le constat : la profondeur de la référence est un sous-ensemble
VOLONTAIRE de ce que dit ECJ (ils sautent les génériques pour rester
« zéro faux positif » ; ils abandonnent les warnings inutilisé). Nous
héritons de la totalité du compilateur — notre avantage structurel n°1
côté diagnostics, et les chantiers n'ont pas à le prouver.

### 2.4 Correctifs rapides (quickfixes)

La référence : **6 fournisseurs** — add-to-throws,
change-variable-type, create-method, implement-members, @RequiresApi +
surround SDK_INT, permission check. Nous : ~20 familles (imports + colis
de dépendance, create variable/method/field, try/catch, throws, cast,
corps manquant, return void, conflits d'import, cast inutile,
point-virgule, ajout de paramètres, signature, inline variable et
constante projet, safe delete, suppression hiérarchique, generators
getter/setter/constructeur/equals/hashCode/toString/override,
entourages, extract).

| Correctif | Référence | Nous | Verdict |
|---|---|---|---|
| Add import / colis de dépendance | import indexé | `quickfix.import.fqn` + `quickfix.dependency` | ✅ NOUS |
| Créer méthode/variable/champ | oui | oui (le champ dans l'AUTRE fichier) | ✅ NOUS |
| Add to throws / try-catch | oui | oui (les deux servis ensemble) | ✅ |
| Changer le type de la variable | oui (sauf `var`) | non — seulement le cast | ❌ (chantier G) |
| Implémenter les membres | intention positionnelle | `stubAbstraites` + generators | ✅ |
| @RequiresApi / surround SDK_INT | oui | non (le lint existe, le correctif n'existe pas) | ❌ (chantier F) |
| Permission check surround | oui (ActivityCompat…) | non | ❌ (chantier F) |
| Cast / suppressions / inline | cast, suppressions | cast inutile, suppressions, inline variable + constante projet | ✅ |

### 2.5 Navigation, survol, renommage, services

| Fonctionnalité | Référence | Nous | Verdict |
|---|---|---|---|
| definition / typeDefinition | PSI resolve + multiResolve | + 3 chemins verrouillés (source/projet/binaire) | ✅ |
| implementation / super | index de sous-types (cap 100) / superSignatures | ECJ + `superDefinition` (extension LSP) | ✅ |
| References + highlights | host (index de mots) | clé de binding + oracle par balayage complet | ✅ NOUS |
| Hiérarchies types/méthodes/appels | rien dans lang-java | typeHierarchy + callHierarchy complets | ✅ NOUS |
| CodeLens | rien | oui (resolve « N référence(s) ») | ✅ NOUS |
| Survol | javadoc + library docs | `hoverRiche` + javadoc markdown + sources attachées + décompilation | ✅ |
| Décompilation | Vineflower (module dédié) | stub interne + commande « voir la source » | ✅ |
| Renommage | FICHIER-LOCAL (clé d'identité) + orchestration host | conflits TYPÉS + preview + overrides opt-in + ressources XML + fichiers (willRenameFiles) | ✅ NOUS |
| Aide de signature | surcharges + paramètre actif | + niveau 4 : texte vivant CASSÉ | ✅ NOUS |
| Inlay hints | var/lambda/paramètres littéraux + chaînage, noms réels sur binaires | idem mais muets sur binaires | 🟡 (chantier H2) |
| Tokens sémantiques | 14 kinds + 6 modificateurs | 8 kinds + 4 modificateurs | 🟡 |
| Plis | imports/corps/commentaires | idem | ✅ |
| Formatage | PAS dans les capacités du backend | 4 styles, à la frappe, plages, idempotent | ✅ NOUS |
| Organiser les imports | oui | oui (+ willSaveWaitUntil) | ✅ |
| Ressources R.* / XML | rien | navigation + renommage Java↔XML, R.txt des AAR | ✅ NOUS |

### 2.6 Performances du moteur

| Dimension | Référence | Nous |
|---|---|---|
| Parsing | reparse COMPLET à chaque édition (LRU 16/6, `reusedSubtrees = 0` assumé), verrou PSI GLOBAL | cache de parse + `SourceFocus` (la source du marqueur réduite à 2 000) |
| Diagnostics | mémo lazy par parse ; permissions mémoïsées par stamp manifeste | mémo par empreintes disque (P8), `diagnoseFast` par fenêtre de confinement, passe PRIORITAIRE zone visible |
| Index | disque par segments + préfixe poussé | IndexNames (SPI) — préfixe poussé |
| Concurrence | verrou global `withParseLock` | verrous par périmètre + ordonnanceur priorisé + annulation coopérative |

---

## 3. Le popup Java — déclenchement déjà aligné

Côté déclenchement, le Java est sain d'avance : nos caractères
déclencheurs de complétion sont `.` et `@` (miroir exact de la
référence), l'aide de signature `(` et `,`, le formatage à la frappe
`}` puis `;`. Le chantier popup du plan Kotlin (anti-rebond 110 ms,
coalescence en vol, `updateSuggestions` hors trame) vit côté HÔTE
Pigma — partagé par les deux langages, rien à refaire ici. Reste en
retour de terrain : le consommateur Pigma ne lit pas encore les
`triggerCharacters` annoncés (constat déjà consigné au plan Kotlin
§3.3).

---

## 4. Ce que NOUS faisons mieux — les avantages à préserver

1. **La vérité du compilateur** : ECJ est LE compilateur qui construit
   Android. La référence assume un moteur maison « zéro faux positif »
   qui saute les génériques et abandonne les warnings inutilisé ; nous
   servons la totalité du JLS — inférence, variance, inutilisé, flux.
   Aucun chantier ne doit affaiblir ça.
2. **Un VRAI serveur LSP** (l'argument du plan Kotlin vaut ici :
   transports, annulation, progressions, reprise, packs ART).
3. **Le renommage industriel** : conflits typés, preview, overrides
   opt-in, ressources Java↔XML (le nom de la ressource dans le code
   ET dans les layouts), renommage de fichier. La référence est
   fichier-locale.
4. **Hiérarchies types/méthodes/appels + codeLens + usages groupés +
   décompilation avec sources attachées** — rien de tout ça dans leur
   backend d'éditeur.
5. **Android sans Gradle** : le dérivateur TOLÉRANT de
   build.gradle/manifest (contrat Android complet : viewBinding,
   dataBinding, nonTransitiveRClass, R.txt des AAR), les classes light
   `*Binding` + `BR` que la référence ne synthétise PAS (R/BuildConfig
   seuls chez eux).
6. **Le colis de dépendance** et le catalogue `libs.` (plan Kotlin §4).
7. La complétion à DEUX SAUTS de chaîne, l'union des types attendus
   (contre leur type seul), les typedef `@IntDef` servis en tête avec
   import statique, 21 annotations `@…Res`, l'aide de signature de
   niveau 4 (texte vivant cassé), le formatage complet.

---

## 5. Les chantiers — par ordre de rentabilité

Même discipline que le plan Kotlin : le POURQUOI, le OÙ, des critères
d'acceptation (des tests). Aucune citation de la référence dans le code.

### Chantier A — Le rangement des membres : les signaux du plan Kotlin (CRITIQUE, moyen)

Le moteur Kotlin porte déjà ces dimensions (chantiers C1/C2/C3 du plan
précédent) ; le moteur Java ne les a PAS. Les quatre signaux manquent,
insérés dans la chaîne APRÈS compatibilité, AVANT nature :

- **A1 poids d'appelable** : membre propre (0) < hérité (2) <
  `java.lang.Object` (4) — le binding ECJ porte `declaringClass`, la
  chaîne de hiérarchie du récepteur est déjà calculée
  (`hierarchyComplete`) ;
- **A2 distance au récepteur** : le membre déclaré par SA classe avant
  celui du supertype (l'index de la classe déclarante dans la chaîne) ;
- **A3 le déprécié coule dans son groupe** : `isDeprecated()` du
  binding — jamais caché, jamais déclassé ailleurs ;
- **A4 en-portée avant auto-import** : un item portant `autoImportFqn`
  se classe APRÈS le type déjà visible sans import.

Acceptation : les peseurs neufs s'insèrent sans rien réordonner à
signal constant (test unitaire de chaîne) ; la session de bout en bout
— sur un récepteur Android, le membre propre et le plus dérivé devant
les hérités ; la suite du module verte.

### Chantier B — La table de popularité Android (CRITIQUE, petit)

L'écart le plus VISIBLE : la référence embarque une TABLE
d'environ 180 chaînes de récepteurs (TextView, Intent, Context,
SharedPreferences, Log, Bundle…) qui dit les membres les plus attendus
par récepteur. Ce n'est PAS l'apprentissage rejeté (G-018 rejette le
ML) : c'est une table DÉTERMINISTE, auditable — TOP = 100, −1 par
rang, plancher 1, la première chaîne de récepteur qui mentionne le nom
gagne.

- **B1** la table embarquée (fichier de données, ~180 chaînes) ;
- **B2** `PeseurPopularite` inséré après compatibilité (avant nature) ;
- **B3** le peseur se TAIT sans la table (poids constant — la chaîne
  est l'ancienne à l'identique).

Acceptation : le test de la table (chaîne × nom → score, bornes,
plancher) ; la session de bout en bout (le membre populaire premier sur
un récepteur connu) ; le silence sur récepteur inconnu.

### Chantier C — Les mots-clés par position (moyen, petit)

Le régime NOM est UNIFORME, le corps de classe n'a AUCUN mot-clé, et
`brea|` hors boucle propose break — l'écart exact du chantier D du
plan Kotlin. Trois jeux sondés sur l'AST ECJ :

- **C1 TOP_LEVEL** : existe — ne rien changer ;
- **C2 CORPS_CLASSE** : `public`, `private`, `protected`, `static`,
  `final`, `abstract`, `synchronized`, `native`, `transient`,
  `volatile`, `strictfp`, `default`, `class`, `interface`, `enum`,
  `record`, `void` + les primitives ;
- **C3 CODE** : le jeu d'instructions (`if`, `else`, `for`, `while`,
  `do`, `switch`, `case`, `default`, `return`, `throw`, `try`, `catch`,
  `finally`, `synchronized`, `assert`, `new`, `instanceof`, `this`,
  `super`, `var`, `final`, `class`, `true`, `false`, `null`, `yield`) +
  primitives ; `break`/`continue` SEULEMENT dans une boucle
  (for/foreach/while/do — `break` aussi dans un switch), la porte
  remonte les parents jusqu'aux frontières méthode/lambda.

Acceptation : le positif ET le négatif — `brea|` dans une boucle
propose break, hors boucle se TAIT ; `publ|` en corps de classe propose
`public` et jamais `break`.

### Chantier D — Les gabarits élargis (petit, très visible)

Nos 16 gabarits vivants couvrent le générique ; il manque la famille
modificateurs, les gabarits Android et les impressions de méthode :

- **D1 modificateurs** : `psf`, `psfi`, `psfs`, `prsf` ;
- **D2 Android** : `logt` (champ TAG coupé à 23), `logd`, `logi`,
  `logw`, `loge`, `logm`, `Toast` (avec l'import) ;
- **D3 impressions** : `soutm` (nom de la méthode courante), `soutp`
  (tous les paramètres), `toar` ;
- **D4 contrôles** : `lazy`, `whilet`, `itli`, `ritar` ;
- **D5 postfixes** : `field`, `not`, `else`, `instanceof`, `new`,
  `stream`, `forEach`, `par`.

Acceptation : le catalogue testé PAR PLACE — chaque gabarit proposé
dans SA place, jamais proposé hors de sa place (l'anti-pollution
actuelle déjà testée).

### Chantier E — Les sous-classes instanciables à `new` (moyen)

`Foo x = new |` propose les classes CONCRÈTES de la hiérarchie du type
attendu (ni abstraite, ni interface). La référence passe par un index
de sous-types ; nous marchons la hiérarchie des BINDINGS ECJ (aucun
index neuf) : `hierarchyComplete(type attendu)`, filtre instanciable,
boost de compatibilité au type attendu, cap 24, auto-import à
l'insertion.

Acceptation : la session de bout en bout — une sous-classe concrète de
Foo proposée, jamais Foo abstrait ni une interface ; le négatif (le
`new Foo()|` complet reste le régime de type).

### Chantier F — Le lint des permissions et les correctifs NewApi (moyen, Android)

Le moteur a déjà `ControlNewApi` (NewApi + InlinedApi + ObsoleteSdkInt
avec échappatoires `@RequiresApi`/`@TargetApi` et garde SDK_INT
intra-méthode). Il manque le reste :

- **F1 `ControlMissingPermission`** : provenance lint, sévérité
  warning, gardes `@RequiresPermission`/`@SuppressLint` et permission
  DÉCLARÉE au manifeste (le contrat Android porte le manifeste — pièce
  neuve), handled = scan de la méthode englobante ; se TAIT sans
  donnée de permission ;
- **F2 le correctif `@RequiresApi(N)`** : sur `android.newApi`, ajoute
  l'annotation (androidx si résoluble, sinon android) ;
- **F3 le correctif « surround with if (SDK_INT >= N) »** : sur une
  instruction non-déclaration d'un corps void.

F2/F3 marchent sur l'ARGUMENT STRUCTURÉ du diagnostic (le chiffre N
vit de l'argument ecj — jamais du message localisé, fiche 065).

Acceptation : le positif et le négatif par test (le garde se TAIT, la
permission déclarée se TAIT) ; les éditions de F2/F3 testées (import +
enveloppe).

### Chantier G — Le correctif « changer le type de la variable » (petit)

`TYPE_MISMATCH` ne propose aujourd'hui que le cast. La référence
propose le remplacement du type DÉCLARÉ par le type de l'expression —
le type attendu vit déjà dans les arguments structurés ecj (argument
2). Ajouter la famille `quickfix.changeType`, garde : jamais sur `var`
(le type déduit).

Acceptation : le test positif (le type déclaré remplacé par celui de
l'initialiseur) ; le négatif (`var` reste au cast).

### Chantier H — Les petits écarts de complétion (petit)

- **H1 les membres de tableau** : `arr.|` propose `length` (champ),
  `clone()` et les méthodes publiques de Object — le binding
  ArrayBinding est muet aujourd'hui ;
- **H2 les noms de paramètres réels des binaires** : les sources
  attachées existent (`SourcesAttachees`, src.zip du JDK) — les
  brancher dans l'inlay (paramètres des appels binaires) et l'aide de
  signature (libellés des surcharges binaires), à la place des
  paramètres muets.

Acceptation : `arr.|` rend length/clone/toString (test session) ; l'inlay
et l'aide de signature rendent les VRAIS noms quand les sources sont
attachées (test sur le stdlib du banc).

---

## 6. Chantiers NON démarrés dans cette session

Ce document est l'ANALYSE : les chantiers A-H ci-dessus sont le plan
d'exécution des sessions suivantes, dans l'ordre §5 — A et B en tête
(les deux chantiers CRITIQUE du rangement), puis les petits par
valeur. La discipline du dépôt s'appliquera : preuve par test,
`checkArchitecture` vert, journal (JOURNAL.md) et version, un chantier
par poussée.

## 7. La suite — XML

Après l'exécution Java (§5), la même analyse pour le moteur XML
(`engine-xml` contre le module `lang-xml` de la référence) : la même
méthode — complétion de balises et d'attributs Android (namespaces,
valeurs de ressources), diagnostics de ressources (validation
aapt-like), navigation vers les fichiers liés (styles, layouts). Le
renommage de ressources Java↔XML du moteur Java sera le socle du plan
XML.
