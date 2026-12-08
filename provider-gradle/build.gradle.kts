// provider-gradle — forge-lsp (ADR 0001, lot L7).
// Le script d'initialisation Gradle vit en RESSOURCE (src/main/resources) :
// AUCUNE dépendance de PROJET — il tourne dans la JVM de Gradle de
// l'utilisateur (ADR 0006). Les tests exécutent de VRAIES builds Gradle en
// sous-processus ; la seule dépendance est EXTERNE et de TEST : elle sert à
// relire le JSON produit (checkArchitecture ne surveille que les dépendances
// de projet et les coordonnées interdites).
dependencies {
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.9.0")
}
