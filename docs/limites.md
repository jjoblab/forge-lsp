# Limites connues — forge-lsp

> La dégradation honnête à l'écrit : ce que les serveurs ne font PAS
> encore, et pourquoi. Chaque limite pointe le lot qui la lève.

## Lot L2 (état courant)

| Limite | Détail | Levée par |
|---|---|---|
| ~~Aucune fonctionnalité de langage (XML, Kotlin)~~ | LEVÉE : Java servi (L4), XML servi (L5), Kotlin étage 1 servi (L6 : complétion membre/contextuelle, diagnostics sûrs, hover, navigation, renommage, formatage, jetons sémantiques, inlay hints, hiérarchies — au vrai protocole, ADR 0009). | — |
| ~~Contribution de capacités des moteurs~~ | LEVÉE (L4) : ADR 0007 — `contributeCapabilities()` fusionne dans `initialize`, le routage va à l'engine du langage du document. | — |
| ~~Index persistant~~ | LEVÉE pour Java (L4) : `IndexJarPersistant` (ADR 0007) — cache disque versionné, invalidation par empreinte de jar. Les autres langages suivront à leur lot. | L6 (l'index XML est en mémoire, incrémental mtime — suffisant à l'échelle res/) |
| Ressources de bibliothèques XML : noms seuls | Le modèle forge-lsp ne porte pas d'archives `.aar` : les NOMS des ressources de bibliothèques viennent des `R.txt` explosés (aucun faux positif `@style/Theme.Material3`), mais les dossiers `res/` explosés des AAR ne sont PAS indexés comme bibliothèques (l'entrée `definirAar` du moteur attend des zips — saut de définition dans les res de bibliothèques indisponible). | L10 (émission du modèle : `resDir` en racine bibliothèque) |
| Corpus LayoutLib | `CorpusLayoutLibTest` s'auto-skippe : le dépôt frère de fixtures n'existe pas dans le bac forge-lsp (`-Dcorpus.racine=…` le sert). | — (porte de sortie conservée) |
| ~~Assemblage fournisseurs → serveur~~ | LEVÉE (L8, ADR 0010) : `server-common` porte la découverte file > static > conventions et l'adaptateur `ModelSource` — prouvée par les fumées sous-processus (le modèle `.forge/workspace.json` du `--workspace` nourrit les moteurs). | — |
| ~~Transport~~ | LEVÉE (L8, ADR 0010) : stdio, socket TCP local et TUYAU NOMMÉ (`--pipe`, socket de domaine Unix — Linux/macOS ; refus honnête sous Windows où la JVM n'ouvre pas d'AF_UNIX). | — |
| ~~Empaquetage~~ | LEVÉE (L8, ADR 0010) : jar lanceur + distribution `bin/`+`lib/` par serveur (`distribuer`), fumées sous-processus, et packs ART dexés (`packsArt`, d8 de Central-Google épinglé, min-api 26). | — |
| Un seul espace de travail | `--workspace` unique par serveur (D5) ; `didChangeWorkspaceFolders` ignoré honnêtement. | — (décision) |
| Notebook | `NotebookDocumentService` non implémenté (défaut lsp4j : null). | — (hors périmètre prompt) |
| ~~Étage 2 Kotlin~~ | LEVÉE (L9, ADR 0011) : `--no-k2` est CONSOMMÉ — le compilateur K2 VÉRITABLE est consulté en sous-processus à la sauvegarde (diagnostics faisant autorité, union dédupliquée, provenance `forge-lsp-k2`, budget du FILS, interruption propre). RESTENT : hover/inlay EXACTS par l'étage 2 (l'Analysis API en sous-processus — chantier à venir, l'oracle CLI ne sert que les diagnostics) ; le pack ART n'embarque PAS le compilateur (55 Mo à dexer — l'hôte le provisionne, dégradation annoncée). | — (suite possible) |
| Suites protocole Kotlin | Les scénarios « cas dorés »/chantiers A–L/utilisateur Compose de code-lsp (protocol/, 10 fichiers) éprouvaient `ServerLanguageKotlin` en direct. DÉCISION L11 (rapport final) : les scénarios SERVIS sont éprouvés au vrai filage (assemblage L6, fumées L8, étage 2 L9, extrémité L10) ; le portage EXHAUSTIF des scénarios historiques devient un travail de SUIVI documenté — jamais une promesse silencieuse. | — (suivi) |
| ~~Reprise après crash d'un moteur~~ | LEVÉE pour `onSnapshot` (L8, ADR 0010) : le moteur fautif est arrêté, RECRÉÉ par sa fabrique, rebranché au client, renourri par l'instantané, et le serveur y REJOUE les documents ouverts du langage. LE BANC DE PANNE EN REQUÊTE est posé (L9, `RepriseRequeteTest`) : la panne se voit au fil comme `-32603` (vérifié au vrai filage), le serveur survit, la requête suivante est servie — le moteur fautif n'est PAS redémarré (décision : la panne d'une requête n'empoisonne pas le moteur). | — |
| Corpus de parité (fiche 010) SUSPENDU | La baseline du digeste structurel du dépôt (`Fiche010ParityCorpusDepotTest`) est SUSPENDUE le temps de la série de chantiers de parité Kotlin : chaque chantier ajoute des fichiers `.kt` et déplacerait la baseline à chaque lot (bruit de revue). ADR 0014 : réactivation à la STABILISATION du moteur — une re-signature unique + revue du diff. | ADR 0014 (réactivation planifiée) |

## Décisions de périmètre assumées

- **`$/cancelRequest`** : intercepté nativement par lsp4j (`RemoteEndpoint`
  annule le future de la requête en attente) ; l'ordonnanceur réagit à
  l'annulation du future en posant le jeton coopératif — le travail
  s'arrête à son prochain point de coupure, réponse `-32800`.
- **Annulation de lsp4j vs registre interne** : `Scheduler.cancelRequest`
  (par id interne) reste disponible pour les annulations internes
  (rafraîchissement, tests) ; le chemin protocole ne dépend pas des ids.
- **Mode sans modèle** : les conventions détectent les racines standard
  mais ne PRÉTENDENT pas un `kind` Android (un manifeste vu sans
  `namespace` resterait un fait inventé) — information seulement.

## Mesures de référence (à confirmer par les lots suivants — §3 du prompt)

| Mesure | Valeur L2 (en processus, tubes croisés) | Cible |
|---|---|---|
| `initialize` (requête complète, capabilities) | **74 ms** | < 300 ms |
| Empreinte lsp4j+gson (jars / dex min-api 26) | 1,55 Mo / 0,70 Mo | couvert par budget serveur < 400 Mo |
