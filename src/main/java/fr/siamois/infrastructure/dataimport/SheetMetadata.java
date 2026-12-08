package fr.siamois.infrastructure.dataimport;

import java.util.List;
import java.util.Map;

/**
 * Le mapping d'un fichier : quelles feuilles alimentent quelle table, et sous quel nom interne chaque en-tête de
 * colonne est lu.
 *
 * @param exact vrai quand le mapping est complet et fait foi tel quel (celui que la personne a corrigé à l'écran
 *              d'import) : aucune feuille ni colonne n'est alors reconnue en plus par son nom habituel, une table sans
 *              feuille n'est pas cherchée sous son nom par défaut, et une colonne marquée
 *              {@link ImportSchema#IGNORED_COLUMN} n'est pas lue
 * @param sheetTypes nom de feuille → libellé du type donné aux lignes de la feuille qui n'en portent pas
 * @param rules nom de feuille → découpages, listes et concaténations de ses colonnes ; jamais lu dans {@code _meta}
 */
public record SheetMetadata(
        Map<String, List<String>> tableToSheets,
        Map<String, Map<String, String>> columnAliases,
        boolean exact,
        Map<String, String> sheetTypes,
        Map<String, ColumnRules> rules
) {
    public SheetMetadata(Map<String, List<String>> tableToSheets, Map<String, Map<String, String>> columnAliases,
                         boolean exact, Map<String, String> sheetTypes) {
        this(tableToSheets, columnAliases, exact, sheetTypes, Map.of());
    }

    public SheetMetadata(Map<String, List<String>> tableToSheets, Map<String, Map<String, String>> columnAliases,
                         boolean exact) {
        this(tableToSheets, columnAliases, exact, Map.of());
    }

    public SheetMetadata(Map<String, List<String>> tableToSheets, Map<String, Map<String, String>> columnAliases) {
        this(tableToSheets, columnAliases, false);
    }

    static SheetMetadata empty() {
        return new SheetMetadata(Map.of(), Map.of());
    }
}
