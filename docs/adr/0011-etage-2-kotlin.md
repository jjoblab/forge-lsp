# ADR 0011 — L'étage 2 Kotlin : le compilateur K2 en sous-processus, décorateur de l'étage 1

- **Date** : 2026-12-08 (lot L9)
- **Statut** : acceptée

## Contexte

La décision D7 fixe deux étages pour Kotlin : le moteur léger réactif
(étage 1, lot L6 — grammaire vendorée, résolveur, diagnostics SÛRS
seulement) et un étage « faisant autorité » optionnel basé sur le
compilateur, chargé à la demande. Le prompt de mission (§7.4) demande :
chargement à la demande, processus séparé OU chargeur isolé, budget
mémoire, diagnostics faisant autorité, désactivable (`--no-k2`), délai
d'activation configurable, interruption propre. Sur ART : jars dexés,
mécanisme documenté.

Le germe existait : `ModeProfondK2` de code-lsp (ADR 0124 « option 2 »,
provenance `palier 3`) — le compilateur VÉRITABLE lancé en sous-processus
par le banc de fidélité (BancFideliteK2Test, porté lot L6). L'option
`--no-k2` était analysée (lsp-core, L2) mais rien ne la consommait
(docs/limites.md).

## Options

1. **Le compilateur dans le processus serveur** (chargeur isolé).
   Rejeté : le compilateur pèse des centaines de Mo de tas à
   l'initialisation — le budget du SERVEUR (cible < 400 Mo, §10) serait
   mangé par l'étage 2 ; un chargeur isolé ne protège pas le tas.
2. **L'API d'analyse du compilateur (Analysis API) en sous-processus**
   avec un petit protocole maison (diagnostics, hover, complétion
   exacts). Rejeté pour L9 : un tel protocole est un chantier à lui
   seul ; les critères d'acceptation du lot portent sur les DIAGNOSTICS
   faisant autorité. Le CLI du compilateur donne déjà les diagnostics
   authentiques du K2 VÉRITABLE.
3. **Le compilateur en SOUS-PROCESSUS par son CLI** (`K2JVMCompiler`),
   la frontière du banc de fidélité devenue service : diagnostics
   d'autorité à la sauvegarde, le tas du serveur intact, l'interruption
   propre par `destroyForcibly`.

## Choix

L'option 3, derrière un DÉCORATEUR du SPI (`EngineKotlinK2 enveloppe
l'étage 1`) :

- **`engine-kotlin-k2/OracleK2`** (le cœur, sans lsp4j) : localise le
  jar du compilateur PAR L'ANCRE (`Class.forName(…, false, …)` — le
  CodeSource sans JAMAIS initialiser le compilateur dans le serveur),
  construit la commande (budget `-Xmx`, `-no-stdlib` + l'ancre stdlib,
  `-language-version`/`-jvm-target` du MODÈLE, `-Xplugin` des plugins
  compilateur actifs, classpath des dépendances + AAR explosés +
  plateforme), exécute, relève les diagnostics du fichier SAUVEGARDÉ
  (les frères compilés avec lui sont filtrés), interrompt par délai et
  par annulation.
- **`engine-kotlin-k2/adapter/EngineKotlinK2`** (la couche protocole) :
  délègue TOUT le SPI à l'étage 1 (construction — AUCUNE dépendance de
  code vers `engine-kotlin`, la table ADR 0001 l'interdit et l'assembleur
  porte le lien) et ajoute : la consultation à `didSave` (JAMAIS sur le
  chemin de frappe — la sauvegarde est l'acte explicite), coalescée par
  un délai (`K2Options.delaiActivationMs`), un FIL dédié (UNE
  consultation à la fois : le budget tient), l'UNION dédupliquée des
  publications (l'étage 1 d'abord — ses diagnostics sont sûrs — puis
  ceux de l'oracle que l'étage 1 n'a pas déjà dits, la provenance
  `forge-lsp-k2` dans le champ `source`), `didClose` vide l'autorité
  périmée, l'indisponibilité se dit UNE FOIS (`window/showMessage`
  info) et laisse l'étage 1 tranquille.
- **La résolution croisée est EXIGÉE** : l'oracle compile le fichier
  sauvegardé AVEC les racines sources de son module et des modules
  frères atteignables (sinon le compilateur inventerait des erreurs sur
  des références inter-modules pourtant valides — l'étage 1 s'interdit
  les faux positifs, l'étage 2 aussi). Les diagnostics des AUTRES
  fichiers sont filtrés.
- **`--no-k2` est consommé** : `LanceurServeur.lancer` gagne une
  variante qui reçoit les options analysées ; `ServeurKotlin` et
  `ServeurTous` assemblent l'étage 1 NU quand le drapeau est posé
  (l'étage 2 est le DÉFAUT — mission : « désactivable », pas « opt-in »).

### Le jar du compilateur : où il vit

`runtimeOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.2.10")`
dans `engine-kotlin-k2` : ses classes ne sont JAMAIS chargées par le
serveur (l'ancre les lit sans les initialiser), mais le jar voyage dans
la distribution (`lib/` du jar lanceur — le Class-Path du manifeste le
pose là). Le sous-processus le trouve de deux façons (`jarsDuCompilateur`) :
`java.class.path` quand il porte déjà la fermeture transitive (tests,
lancement par `-cp`), sinon TOUS les jars du répertoire du compilateur
(lancement par `java -jar` : la distribution Gradle y a posé stdlib,
script-runtime, reflect, daemon et coroutines — les compagnons de la
POM de l'embarqué).

### ART

Le pack ART (`packsArt`) EXCLUT le jar du compilateur (55 Mo à dexer :
le pack passerait de ~10 Mo à des dizaines, le temps de CI avec). Sur
ART, l'étage 2 dégrade honnêtement : l'ancre ne trouve pas le jar, le
message d'info le dit, l'étage 1 sert seul. Un hôte qui veut l'étage 2
provisionne le jar dexé à côté du pack (documenté dans limites.md).

## Conséquences

- La distribution `forge-lsp-kotlin` passe de ~10 Mo à ~35 Mo compressés
  (le compilateur embarqué) — le prix de l'autorité embarquée. Les
  autres distributions ne bougent pas (server-all : +compilateur aussi,
  il sert le Kotlin).
- L'étage 2 diagnostique à la SAUVEGARDE (le document au disque) : un
  tampon modifié non sauvegardé n'est pas relu — contrat documenté.
- L'étage 2 ne sert PAS encore hover/inlay exacts ni la vérification
  continue de l'étage 1 (l'option 2 de l'ADR 0124 de code-lsp restait
  ouverte : c'est la suite possible, l'Analysis API en sous-processus —
  voir limites.md).
- La table ADR 0001 s'est élargie : `server-kotlin` et `server-all`
  dépendent de `engine-kotlin-k2` (l'assembleur porte le lien ; aucune
  arête `engine-kotlin ↔ engine-kotlin-k2` — l'étage 2 reçoit l'étage 1
  par construction).
- Le banc de panne EN REQUÊTE (limite L8 « un moteur qui échoue en
  requête n'est pas redémarré ») est pris de face par
  `RepriseRequeteTest` : la panne se voit au fil comme une erreur
  JSON-RPC `-32603` (le comportement de lsp4j 0.21.2, VÉRIFIÉ par le
  test au vrai filage sur tuyaux), le serveur survit, la requête
  suivante est servie. (Leçon intermédiaire : la première version du
  test lisait les cadres EN CARACTÈRES — la désynchronisation octets/
  caractères du lot L8 s'est reproduite ; le lecteur du test lit en
  octets.)
