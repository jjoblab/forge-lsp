package jo.forge.lsp.engine.xml.completion

/**
 * Le CATALOGUE CURÉ du MANIFESTE (chantier D du plan de parité XML) :
 * la référence le fait par table — les balises avec leurs ENFANTS
 * admissibles, les attributs par balise, et les VALEURS FERMÉES
 * connues (`android:exported` → true|false — la même épreuve que le
 * chantier B : un ensemble fermé sert la complétion de valeur).
 *
 * Conservatoire (X4) : une balise INCONNUE du catalogue ne propose
 * RIEN (ni enfants, ni attributs — jamais de candidat inventé) ; les
 * attributs usuels `tools:` restent servis par la liste fixe de la
 * complétion générique.
 */
internal object CatalogueManifeste {
    /** Une balise du manifeste : ses enfants et ses attributs admissibles. */
    internal data class BaliseManifeste(
        /** Les balises ENFANTS admissibles (ordre curé). */
        internal val enfants: List<String>,
        /** Les attributs par nom local — les VALEURS FERMÉES connues. */
        internal val attributs: Map<String, List<String>>,
    )

    /**
     * Les racines du manifeste (un document en propose UNE — `manifest`).
     */
    internal val RACINES: List<String> = listOf("manifest")

    /**
     * La table curée — balise → enfants admissibles + attributs.
     */
    internal val BALISES: Map<String, BaliseManifeste> =
        mapOf(
            "manifest" to
                BaliseManifeste(
                    enfants =
                        listOf(
                            "application", "uses-permission", "uses-permission-sdk-23",
                            "uses-feature", "permission", "permission-tree", "permission-group",
                            "instrumentation", "queries", "supports-screens",
                            "compatible-screens", "uses-sdk", "uses-configuration",
                            "supports-gl-texture",
                        ),
                    attributs =
                        mapOf(
                            "package" to emptyList(),
                            "android:versionCode" to emptyList(),
                            "android:versionName" to emptyList(),
                        ),
                ),
            "application" to
                BaliseManifeste(
                    enfants =
                        listOf(
                            "activity", "activity-alias", "service", "receiver",
                            "provider", "meta-data", "uses-library",
                        ),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:label" to emptyList(),
                            "android:icon" to emptyList(),
                            "android:theme" to emptyList(),
                            "android:allowBackup" to listOf("true", "false"),
                            "android:debuggable" to listOf("true", "false"),
                            "android:hardwareAccelerated" to listOf("true", "false"),
                            "android:largeHeap" to listOf("true", "false"),
                            "android:supportsRtl" to listOf("true", "false"),
                            "android:usesCleartextTraffic" to listOf("true", "false"),
                        ),
                ),
            "activity" to
                BaliseManifeste(
                    enfants = listOf("intent-filter", "meta-data"),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:exported" to listOf("true", "false"),
                            "android:label" to emptyList(),
                            "android:icon" to emptyList(),
                            "android:theme" to emptyList(),
                            "android:permission" to emptyList(),
                            "android:enabled" to listOf("true", "false"),
                            "android:launchMode" to
                                listOf(
                                    "standard", "singleTop", "singleTask", "singleInstance",
                                    "singleInstancePerTask",
                                ),
                            "android:screenOrientation" to
                                listOf(
                                    "unspecified", "behind", "landscape", "portrait",
                                    "reverseLandscape", "reversePortrait", "sensorLandscape",
                                    "sensorPortrait", "sensor", "fullSensor", "nosensor",
                                    "user", "fullUser", "userLandscape", "userPortrait",
                                    "locked",
                                ),
                            "android:noHistory" to listOf("true", "false"),
                            "android:parentActivityName" to emptyList(),
                            "android:windowSoftInputMode" to
                                listOf(
                                    "stateUnspecified", "stateUnchanged", "stateHidden",
                                    "stateAlwaysHidden", "stateVisible", "stateAlwaysVisible",
                                    "adjustUnspecified", "adjustResize", "adjustPan",
                                    "adjustNothing",
                                ),
                        ),
                ),
            "activity-alias" to
                BaliseManifeste(
                    enfants = listOf("intent-filter", "meta-data"),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:targetActivity" to emptyList(),
                            "android:exported" to listOf("true", "false"),
                            "android:enabled" to listOf("true", "false"),
                            "android:label" to emptyList(),
                        ),
                ),
            "service" to
                BaliseManifeste(
                    enfants = listOf("intent-filter", "meta-data"),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:exported" to listOf("true", "false"),
                            "android:enabled" to listOf("true", "false"),
                            "android:label" to emptyList(),
                            "android:icon" to emptyList(),
                            "android:permission" to emptyList(),
                            "android:foregroundServiceType" to emptyList(),
                            "android:stopWithTask" to listOf("true", "false"),
                        ),
                ),
            "receiver" to
                BaliseManifeste(
                    enfants = listOf("intent-filter", "meta-data"),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:exported" to listOf("true", "false"),
                            "android:enabled" to listOf("true", "false"),
                            "android:label" to emptyList(),
                            "android:permission" to emptyList(),
                        ),
                ),
            "provider" to
                BaliseManifeste(
                    enfants = listOf("meta-data", "grant-uri-permission", "path-permission"),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:authorities" to emptyList(),
                            "android:exported" to listOf("true", "false"),
                            "android:enabled" to listOf("true", "false"),
                            "android:readPermission" to emptyList(),
                            "android:writePermission" to emptyList(),
                            "android:grantUriPermissions" to listOf("true", "false"),
                        ),
                ),
            "intent-filter" to
                BaliseManifeste(
                    enfants = listOf("action", "category", "data"),
                    attributs =
                        mapOf(
                            "android:label" to emptyList(),
                            "android:icon" to emptyList(),
                            "android:priority" to emptyList(),
                            "android:autoVerify" to listOf("true", "false"),
                        ),
                ),
            "action" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs = mapOf("android:name" to emptyList()),
                ),
            "category" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs = mapOf("android:name" to emptyList()),
                ),
            "data" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:scheme" to emptyList(),
                            "android:host" to emptyList(),
                            "android:port" to emptyList(),
                            "android:path" to emptyList(),
                            "android:pathPrefix" to emptyList(),
                            "android:pathPattern" to emptyList(),
                            "android:mimeType" to emptyList(),
                        ),
                ),
            "meta-data" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:value" to emptyList(),
                            "android:resource" to emptyList(),
                        ),
                ),
            "uses-permission" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:maxSdkVersion" to emptyList(),
                        ),
                ),
            "uses-permission-sdk-23" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:maxSdkVersion" to emptyList(),
                        ),
                ),
            "uses-feature" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:required" to listOf("true", "false"),
                            "android:glEsVersion" to emptyList(),
                        ),
                ),
            "uses-library" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:required" to listOf("true", "false"),
                        ),
                ),
            "instrumentation" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:name" to emptyList(),
                            "android:targetPackage" to emptyList(),
                            "android:label" to emptyList(),
                            "android:functionalTest" to listOf("true", "false"),
                        ),
                ),
            "queries" to
                BaliseManifeste(
                    enfants = listOf("intent", "package", "provider"),
                    attributs = emptyMap(),
                ),
            "supports-screens" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:smallScreens" to listOf("true", "false"),
                            "android:normalScreens" to listOf("true", "false"),
                            "android:largeScreens" to listOf("true", "false"),
                            "android:xlargeScreens" to listOf("true", "false"),
                            "android:resizeable" to listOf("true", "false"),
                            "android:anyDensity" to listOf("true", "false"),
                        ),
                ),
            "compatible-screens" to
                BaliseManifeste(
                    enfants = listOf("screen"),
                    attributs = emptyMap(),
                ),
            "screen" to
                BaliseManifeste(
                    enfants = emptyList(),
                    attributs =
                        mapOf(
                            "android:screenSize" to listOf("small", "normal", "large", "xlarge"),
                            "android:screenDensity" to
                                listOf("ldpi", "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"),
                        ),
                ),
        )
}
