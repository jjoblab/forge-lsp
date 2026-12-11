# ADR 0015 — Le colis data des correctifs XML (l'entrée `values` de l'extraction)

- **Date** : 2026-12-12 (chantier G du plan de parité XML
  `docs/plan-parite-xml.md`)
- **Statut** : acceptée

## Contexte

Le correctif `xml.texteEnDur` (« extraire vers `@string/…` ») exige DEUX
effets : remplacer le littéral dans le layout, et CRÉER l'entrée
`<string name="…">valeur</string>` dans le fichier `res/values` le plus
proche. Le moteur XML ne fait AUCUNE E/S (règle du dépôt : un serveur
n'écrit pas hors de l'espace de travail sans son hôte) et ne connaît
même pas le système de fichiers — il ne voit que des documents OUVERTS.

Le lot L16 a déjà tranché ce cas pour Kotlin : le colis de DÉPENDANCE —
le CodeAction porte un `data` JSON (l'artefact voulu), l'HÔTE réalise
l'effet (ajouter la dépendance au build, la résoudre, réindexer).

## Options

1. **Le moteur écrit l'entrée lui-même** : E/S directe dans
   `res/values/strings.xml` — rejeté : le moteur n'a pas de système de
   fichiers, et un serveur qui écrit des fichiers fermés casse le
   contrat de synchronisation (l'hôte possède les tampons).
2. **Une seconde édition `WorkspaceEdit` vers le fichier values** :
   l'entrée s'appliquerait par le CLIENT — rejeté : le moteur ne connaît
   pas le chemin du `res/values` le plus proche (le document ouvert
   n'a pas de racine de module), et écrire dans un fichier que personne
   n'a ouvert est fragile (conflits de tampon, formatage de l'insertion).
3. **Le colis data (miroir L16)** : le correctif porte l'édition du
   document courant (`@string/<nom>`) ET un `data` qui dit l'artefact
   (`type`, `name`, `value`) — l'hôte (Pigma ou l'éditeur) crée l'entrée
   dans le fichier values de SON choix, avec SES règles d'écriture.

## Choix

L'option 3 — [QuickfixXml] gagne un champ `data: Map<String, String>`
(vide par défaut : les correctifs texte purs ne changent pas), et
l'adaptateur traduit un colis non vide en `CodeAction.data` JSON,
exactement comme le colis de dépendance Kotlin.

## Conséquences

- Le moteur reste SANS E/S : ses correctifs restent des éditions de
  documents ouverts + des colis déclaratifs.
- L'hôte qui ignore le colis applique quand même l'édition du document
  (le layout référence `@string/<nom>`) — l'entrée manquante est alors
  signalée par la règle `xml.referenceNonResolue` : la boucle se referme
  honnêtement.
- Le format du colis (`type`, `name`, `value`) est le CONTRAT de
  l'hôte : il vivra dans la documentation des éditeurs quand un hôte
  l'implémentera (le pont Pigma en est le premier candidat).
