# Plan de parité XML — le moteur contre la référence de l'atelier

> Le plan issu de l'analyse en profondeur du **serveur XML de CodeAssist**
> (dépôt `tyron12233/CodeAssist`, clone du 2026-12-11, branche `main` —
> module `lang/lang-xml` (23 fichiers, volontairement agnostique d'Android :
> la connaissance Android est injectée par six « seams » implémentés côté
> hôte `app/ide-core` : contributor de complétion, résolveur de valeurs,
> checkers de balises et d'attributs, hôte de ressources) confronté à notre
> `engine-xml` (+ `server-xml`, `lsp-core`).
>
> **Règle de citation** : CodeAssist est nommé ICI SEULEMENT — jamais dans
> le code, les commentaires de code, les messages de commit ou les
> identifiants (exigence du propriétaire). Dans le code, la formule est
> « la référence de l'atelier » ou rien.
>
> Objectif : **faire mieux que la référence**, pas la copier. Leur pari —
> un module XML MINIMAL (parseur PSI projeté en DOM neutre, re-parse
> complet assumé, tout le sens Android injecté par l'hôte) — achète la
> simplicité ; il paie en profondeur de CATAROGUES (manifest seul curated,
> ni menu, ni anim, ni navigation, ni polices). Notre pari — le genre de
> document (LAYOUT, VALUES, DRAWABLE, MENU, ANIMATION, ANIMATEUR,
> NAVIGATION, TRANSITION, POLICE, XML_APP) avec un catalogue par genre —
> est PLUS RICHE ; nous comblons le formatage, la validation d'attributs
> et la navigation bibliothèques.

---

## 1. La méthode

Chaque fonctionnalité de la référence a été localisée dans son code
(module `lang-xml` + les implémentations de production côté hôte :
contributor Android, checkers, services de navigation et de ressources),
puis confrontée à notre implémentation (`engine-xml`, 77 fichiers,
parseur maison tolérant + index mtime + catalogue plateforme). La même
grille que les plans Kotlin et Java : ✅ parité au moins égale · 🟡
partiel (écart réel) · ❌ absent.

---

## 2. La grille de parité — fonctionnalité par fonctionnalité

### 2.1 Parsing et complétion

Leur parseur : le VRAI PSI XML d'IntelliJ projeté en DOM neutre
(`PsiXmlProjection`), re-parse COMPLET à chaque changement (assumé :
fichiers petits). Le nôtre : parseur MAISON à main levée, tolérant, avec
reprises typées (balise non fermée, fermante orpheline, fermante
incohérente refermant implicitement, guillemet non refermé) — le même
budget « re-parse complète », aucune dépendance externe.

| Fonctionnalité | Référence | Nous | Verdict |
|---|---|---|---|
| Complétion de BALISES layout | widgets framework EXHAUSTIFS (`android.jar`) + vues custom du classpath (FQCN) | catalogue plateforme + vues projet (XP5, cap 50) | 🟡 (notre catalogue ≈ 37 vues + enrichissement — le leur est exhaustif) |
| Complétion de balises MANIFEST | catalog curated (manifest, application, activity…) | **AUCUNE** (le manifest n'est jamais complété) | ❌ (chantier D) |
| Complétion de balises DRAWABLE | catalog (15 racines + enfants par parent) | catalog fixe (15 racines + enfants, XP12 adaptive-icon) | ✅ |
| Complétion VALUES (entrées) | rien de dédié | `string/plurals/color/dimen/…` + `parent=` de style (projet + bibliothèques + thèmes framework) | ✅ NOUS |
| Complétion MENU / ANIM / ANIMATEUR / NAVIGATION / TRANSITION / POLICE / XML_APP | rien (seuls layout/drawable/manifest sont « flavored ») | un catalogue PAR GENRE | ✅ NOUS |
| Attributs d'une balise layout | hiérarchie `attrs.xml` + hiérarchie `android.jar` + substitutions AppCompat + `layout_*` du PARENT + custom `app:` | styleables de la chaîne de super-classes + styleables du parent + `tools:` + `xmlns` en frappe | ✅ |
| Attributs `tools:` | catalog curated + OVERRIDES de chaque attribut accepté (`tools:text`…) | liste fixe (10 attributs) | 🟡 |
| `xmlns:` en frappe + URI en valeur | oui + `additionalEdits` déclarant le namespace manquant sur la racine | oui (android/tools/app→res-auto) | ✅ |
| Valeurs d'attribut `@type/name` | locales AVEC APERÇU de la valeur résolue + framework APRÈS `@android` tapé + `?attr/` après `?` + `@+id/` snippet + enums/fanions | `@type/` puis noms (projet puis bibliothèques) + `@android:` + `?attr/` + enums/fanions (cap 60) | 🟡 (pas d'aperçu de valeur — chantier E) |
| Déclencheurs | gating `isIncomplete` (`@android`, `?android`) | `<`, `/`, `:`, `=`, `@`, `.` | ✅ |
| `data binding` `<layout>/<data>/<variable>/<import>` | balises spéciales du tag checker | exemption de tailles SEULEMENT — et une ASYMÉTRIE de garde peut signaler `xml.tagInconnu` sur `<layout>` | ❌ BUG (chantier A) |

### 2.2 Validation / diagnostics

| Dimension | Référence | Nous | Verdict |
|---|---|---|---|
| Syntaxe / reprises | `xml.syntax` (PSI) | 5 codes typés (non fermée, orpheline, incohérente, guillemet, entité) | ✅ NOUS (reprises typées) |
| Namespace manquant | + quickfix `addNamespace` | + quickfix `insertXmlnsAndroid` | ✅ |
| Attribut dupliqué | ✅ | ✅ | ✅ |
| Tailles manquantes | WARNING + quickfix `addSize` | WARNING, PAS de quickfix | 🟡 |
| `@+id` dupliqué | ✅ | ✅ (layout + menu) | ✅ |
| `<include>` sans layout / `<merge>` non racine | ✅ | ✅ | ✅ |
| `<fragment>` sans classe | ✅ | rien | ❌ (chantier G) |
| ENFANT ILLÉGAL (X n'est pas un ViewGroup) | ✅ | rien | ❌ (chantier G) |
| TEXTE EN DUR (`SetTextI18n`) | WARNING + quickfix EXTRACT vers `@string` | rien (le moteur Java l'a — le moteur XML non) | ❌ (chantier G) |
| Balise inconnue | ✅ + quickfix RENOMMER (Levenshtein, 2 suggestions) | ✅ (layout seul) + quickfix renommer (préfixe commun puis Levenshtein, ≤ 4) | ✅ |
| **Attribut INCONNU** sur balise connue | ✅ (layout seul, seams conservateurs) + quickfix SUPPRIMER | **rien** | ❌ (chantier B) |
| **VALEUR HORS ENSEMBLE FERMÉ** (enum/fanion/booléen) | ✅ (message avec les valeurs attendues) | **rien** | ❌ (chantier B) |
| Référence `@type/name` non résolue | WARNING + quickfixes CRÉER valeur / CRÉER fichier (I/O hôte) | ERREUR (WARNING si AAR douteux), silence en index froid | 🟡 (nous plus stricts, sans quickfix de création) |
| Entrée sans `name` / nom dupliqué | ✅ | ✅ | ✅ |
| Manifest : composant sans `android:name` | rien (catalog seul) | ✅ | ✅ NOUS |
| `tools:ignore` honoré | non (dans lang-xml) | non | = |
| Règles par genre | layout + values + manifest (composants) | layout + values + manifest + menu (ids) | ✅ NOUS |

Bilan : les COMPTES de codes sont voisins (~15), mais les FAMILLES
diffèrent — ils ont la validité d'ATTRIBUTS et le texte en dur, nous
avons les reprises typées et le manifest.

### 2.3 Correctifs rapides

La référence en sert **7** (addNamespace, extractToString, addSize,
renameTag, removeAttribute, createValueResource, createResourceFile).
Nous en servons **2** (insertXmlnsAndroid, renommerBalise). Le chantier
B (removeAttribute) et le chantier G (addSize, extract) comblent
l'essentiel — les corrections de CRÉATION de ressource exigent l'I/O
hôte (déportées côté serveur, comme le colis de dépendance du plan
Kotlin).

### 2.4 Navigation, survol, présentation

| Fonctionnalité | Référence | Nous | Verdict |
|---|---|---|---|
| Définition sur `@type/name` | TOUTES les configs + framework (données SDK) + `<attr>` + classes (custom views, composants manifest, `tools:context`, `onClick`, `app:layoutManager`) | PROJET seul (framework/bibliothèque → liste vide D3) | 🟡 (chantier F) |
| References / usages | index INVERSE fichier→ressource (couvre `R.type.name` en Java, classes et champs binding, parents de styles, `tools:context`) | déclarations + documents OUVERTS seulement | 🟡 (chantier F) |
| Renommage | service hôte (ressources, bindings) | prepareRename + rename dans le MOTEUR (entrées values + `@+id` déclarants ; refuse framework/par-fichier/index froid) | ✅ NOUS (dans le moteur) |
| documentHighlight | (via éditeur) | ✅ (déclarations + ouverts) | ✅ |
| Survol | quick doc riche (formats, enum/fanions, « Declared by », valeur par configuration) | texte brut (formats) | 🟡 |
| Plis | corps de balises + COMMENTAIRES | corps de balises (le DOM ne modélise pas les commentaires) | 🟡 (chantier I) |
| Structure / symboles | ✅ (nom de balise ou `name`, plafond 2000) | ✅ hiérarchique (kind CONTENEUR/VUE, `string[hello]`, FQCN en détail) | ✅ |
| **Tokens sémantiques** | namespace + références de ressources | **non servi** | ❌ (chantier H) |
| **Inlay hints** (aperçu `@type/name`) | ✅ (résolveur, ≤ 30 caractères) | non | ❌ (chantier E) |
| Aide de signature (valeur d'attribut) | ✅ (`describeValue` : type, enum, fanions) | non | ❌ (chantier E) |
| **Couleurs** (documentColor / colorPresentation) | rien côté LSP (swatches d'éditeur) | ✅ (`#RGB…`, `@color/` résolues) | ✅ NOUS |
| linkedEditingRange / selectionRange | rien | ✅ | ✅ NOUS |
| Formatage | **PARITÉ ANDROID STUDIO** : ordre des attributs (xmlns > id > name > style > `layout_*` > width/height > `android:*`), un-attribut-par-ligne (layouts), groupes de blocs (manifest), IF_LONG (values), contenu mixte intouché | **RÉ-INDENTATION SEULE** (profondeur logique, continuation +1, refus honnête sur document cassé) | ❌ (chantier C — le plus grand écart VISIBLE) |

### 2.5 Modèle de ressources et performances

| Dimension | Référence | Nous |
|---|---|---|
| Découverte | index incrémental disque `"type/name"` + repository SAX avec ORDRE DE FUSION (AARs → modules dépendants → module) + fallback PAR FICHIER rejeté (scan tolérant) | index mtime (fichier inchangé jamais re-parsé), AAR en ZIP + R.txt des AAR explosés (sans re-dézipper) |
| Framework | ASM sur `android.R$*` (NOMS seuls, pas de valeurs) + `public-final.xml` | `public-final.xml` (garde + complétion `@android:`) |
| Buffers ouverts | le repository les voit (valeurs non sauvées) | la complétion voit le tampon ; les RÈGLES ne voient que l'index disque |
| Incrémental | re-parse complète (assumé) | re-parse complète (assumé) + index mtime incrémental |
| `R.java` parsé | non (l'index nourrit la classe R synthétique) | non (R.txt des AAR) |

---

## 3. Le popup XML — déclenchement

Nos déclencheurs (`<`, `/`, `:`, `=`, `@`, `.`) couvrent les positions
frappées ; la référence borne plutôt par le gating `isIncomplete`
(`@android` tapé, `?android` tapé). Les deux approches se valent côté
hôte (le rétrécissement local de Pigma travaille sur la liste rendue).
Rien à refaire ici tant que le consommateur ne lit pas les
`triggerCharacters` (constat partagé des plans précédents).

---

## 4. Ce que NOUS faisons mieux — les avantages à préserver

1. **Les catalogues PAR GENRE** : values (avec `parent=` de style et
   thèmes framework), menu (avec `app:` AppCompat), anim/animator,
   navigation, transition, polices, xml-app — la référence ne « flave »
   que layout/drawable/manifest.
2. **Le provider de COULEURS LSP** (`documentColor`/`colorPresentation`)
   — la référence n'a que des swatches d'éditeur captifs.
3. **La navigation dans le MOTEUR** : prepareRename + rename, references,
   documentHighlight, linkedEditingRange, selectionRange — la référence
   délègue tout à des services IDE.
4. **Les reprises typées du parseur** (fermante incohérente avec
   refermeture implicite, guillemet, entités) — le PSI d'IntelliJ
   rapporte, le nôtre EXPLIQUE.
5. **L'index mtime + les R.txt des AAR explosés** (les ressources
   transitives sans re-dézipper les archives).
6. Le manifest : la règle `composantSansNom` (eux n'ont que le catalog
   de complétion — qu'il faudra pourtant égaler, chantier D).

---

## 5. Les chantiers — par ordre de rentabilité

Même discipline que les plans précédents : le POURQUOI, le OÙ, des
critères d'acceptation (des tests). Aucune citation de la référence
dans le code.

### Chantier A — La garde data-binding (CRITIQUE, petit — un BUG)

L'exemption de tailles connaît `<layout>/<data>/<variable>/<import>`
mais la règle de balise inconnue NON — un layout data-binding peut
déclencher `xml.tagInconnu` sur son conteneur. La preuve d'asymétrie
vit dans `ReglesLayout.BALISES_SPECIALES` contre
`ReglesTagUnknown`/`CompletionXml.BALISES_SPECIALES_NAMES` : UNE SEULE
liste partagée fait foi.

Acceptation : un layout `<layout><data><variable/></data><TextView…/>`
ne signale JAMAIS `xml.tagInconnu` (test positif ET négatif — la balise
réellement inconnue signale toujours).

### Chantier B — La validité des attributs (CRITIQUE, moyen)

Le plus grand écart de VALIDATION : nous ne disons rien d'un attribut
inconnu sur une balise connue, ni d'une valeur hors ensemble fermé. Le
catalogue des styleables (qui NOURRIT déjà la complétion) devient la
preuve partagée des deux règles — seams conservateurs comme la
référence : sans preuve (styleable inconnu, balise non-vue, valeur
`@…`/`?…`/`@{…}`) ⇒ SILENCE :

- **B1 `xml.attributInconnu`** (layout seul, WARNING) : attribut
  préfixé `android:` absent des styleables de la chaîne de balise ;
  quickfix SUPPRIMER l'attribut (nom + valeur + espace) ;
- **B2 `xml.valeurHorsEnsemble`** (WARNING) : valeur littérale hors
  enums/fanions/booléens de l'attribut — le message liste les valeurs
  attendues (≤ 8).

Acceptation : le positif et le négatif par règle ; le silence sans
preuve (balise inconnue, attribut `tools:`/`xmlns:`, valeur de
référence) ; les quickfixes testés.

### Chantier C — Le formatage Android Studio (CRITIQUE, moyen)

Notre formateur ré-IDENTE ; la référence ré-ORGANISE : ordre canonique
des attributs (`xmlns:android` > autres xmlns > `android:id` >
`android:name` > `name` > `style` > non-préfixés > `layout_width` >
`layout_height` > `layout_*` > `width`/`height` > `android:*` > reste),
un attribut par ligne (layouts), ligne vide entre blocs de genres
différents (manifest), `IF_LONG` (values). Le chantier étend
`FormatXml` : l'ordre des attributs par plages D'ABORD (une édition
d'échange des paires nom="valeur"), le re-ligne ensuite (un attribut
par ligne selon le genre) — le contenu des valeurs JAMAIS retouché, le
contenu mixte et `xml:space="preserve"` intouchés, le refus honnête sur
document cassé conservé.

Acceptation : les golden de formatage par genre (layout, manifest,
values) ; l'idempotence (formater deux fois = une édition) ; le
formatage par plage ne sort JAMAIS de la plage.

### Chantier D — La complétion du manifest (moyen)

Le manifest n'est JAMAIS complété chez nous. Un catalog curated (la
référence le fait par table) : les balises (manifest, application,
activity, activity-alias, service, receiver, provider,
intent-filter, action, category, data, uses-permission, uses-feature,
meta-data, compatible-screens, supports-screens…) avec leurs enfants
admissibles, et les attributs par balise (`android:name`,
`android:exported`, `android:permission`…). Les valeurs fermées connues
(`android:exported` → true/false) par la même épreuve du chantier B.

Acceptation : `activ|` sous `<application>` propose `activity` ;
`andro|` sur `<activity>` propose `android:name`/`android:exported` ;
le négatif : la complétion du manifest ne propose JAMAIS une balise
enfant interdite.

### Chantier E — Les indices inlay et l'aide de signature (moyen)

- **E1 inlay `@type/name`** : l'aperçu de la valeur résolue (≤ 30
  caractères) ancré après le guillemet fermant — l'index porte déjà la
  valeur littérale des entrées values ;
- **E2 l'aide de signature de valeur** : `android:x = true | false |
  a | b | @string/…` (le format de l'attribut + ses enums/fanions) —
  la même preuve que B2.

Acceptation : l'inlay rend la valeur d'un `@string/hello` déclaré ;
l'aide de signature rend l'ensemble fermé d'un attribut enum.

### Chantier F — La navigation au-delà du projet (moyen)

- **F1 les définitions BIBLIOTHÈQUES** : `@type/name` déclaré dans un
  AAR → la ressource xml de l'archive (lecture en ZIP, l'index AAR
  existe déjà) ;
- **F2 les références au-delà des documents OUVERTS** : l'index des
  références (`res/` + les racines Java/Kotlin — `R.type.name` en code)
  — une passe d'indexation dédiée comme `IndexResources` (mtime,
  annulation, reprise) ;
- **F3 `tools:context` / `app:layoutManager` / `android:onClick`** :
  la cible de classe (le nom de la vue custom et le composant du
  manifest résolvent déjà côté moteur Java — la passerelle vit côté
  serveur).

Acceptation : la définition mène à l'entrée AAR (test sur le banc) ; les
références voient un `R.string.x` du code Java fermé ; `tools:context`
mène à la classe.

### Chantier G — Les règles manquantes (petit)

- **G1 `xml.enfantIllegal`** (ERREUR) : une balise Vue non-ViewGroup
  qui CONTIENT une vue (la chaîne de super-classes du catalogue le
  prouve — exemptés : `requestFocus`, `tag`, `merge`, `include`…) ;
- **G2 `xml.fragmentSansClasse`** (ERREUR) : `<fragment>` sans
  `android:name` ni `class` ;
- **G3 `xml.texteEnDur`** (WARNING) : texte en dur dans
  `android:text`/`hint`/`contentDescription` (miroir de la règle Java
  SetTextI18n — la PLAGE vit dans le XML) + quickfix EXTRAIT vers
  `@string/…` (création de l'entrée dans le fichier values le plus
  proche, I/O par le serveur) ;
- **G4 le quickfix `addSize`** : tailles manquantes → insertion de
  `layout_width`/`layout_height` à `wrap_content` (après le dernier
  attribut).

Acceptation : le positif et le négatif par règle ; les éditions de G3/G4
testées.

### Chantier H — Les tokens sémantiques (petit)

Deux légendes suffisent au XML : PRÉFIXE DE NAMESPACE (la déclaration
et ses USAGES) et RÉFÉRENCE DE RESSOURCE (`@type/name`, `?attr/name`,
`@+id/`). La classification vit déjà dans `ReferencesXml.referenceSub`.

Acceptation : la légende annoncée ; les plages rendues couvrent
déclaration et usages ; les documents cassés rendent la PARTIE
parsable.

### Chantier I — Les plis de commentaires (petit)

Le DOM ne modélise pas les commentaires : les plis s'arrêtent aux
corps de balises. Étendre le parseur (un nœud COMMENT léger, sans
contenu) puis le plieur (`<!--...-->`).

Acceptation : un commentaire multi-lignes se replie ; un commentaire
mono-ligne JAMAIS ; les golden de parsing inchangés (le nœud n'entre
pas dans la structure).

---

## 6. Chantiers NON démarrés dans cette session

Ce document est l'ANALYSE : les chantiers A-I ci-dessus sont le plan
d'exécution des sessions suivantes, dans l'ordre §5 — A en TÊTE (c'est
un BUG), puis B et C (les deux chantiers CRITIQUE), puis les petits par
valeur. La discipline du dépôt s'appliquera : preuve par test,
`checkArchitecture` vert, journal (JOURNAL.md) et version, un chantier
par poussée.

## 7. La suite

Avec ce plan, les TROIS analyses prévues sont livrées (Kotlin, Java,
XML). L'exécution suit l'ordre des plans : les chantiers Java (§5 du
plan Java — A et B en tête), puis les chantiers XML (A le bug d'abord),
le plan de renommage global restant en attente du propriétaire.
