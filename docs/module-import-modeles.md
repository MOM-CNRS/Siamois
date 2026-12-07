# Modèles d'import — conception et fonctionnement

Un **modèle d'import** décrit comment lire un fichier Excel dont les feuilles et les colonnes ne portent pas les
noms attendus par SIAMOIS : quelle feuille alimente quelle table, quelle colonne alimente quel champ. Il remplace,
au choix de la personne qui importe, la feuille `_meta` du fichier. Le format de l'import lui-même
([format-import-projet.md](format-import-projet.md)) ne change pas.

> **Statut au 2026-12-04 : implémenté** sur la branche `feat/import-templates` (lots 1 à 5). Le langage du modèle est
> celui du mapping v3, lu dans le sens de l'import : [mapping-description-langage.md](mapping-description-langage.md) §7.
> Le module d'export, dont celui-ci reprend la forme, est décrit dans [module-export-modeles.md](module-export-modeles.md).

## 1. Ce que fait un modèle, et ce qu'il ne fait pas

Il fait **du mapping direct** : une colonne du fichier alimente un champ de l'import.

- Dans le périmètre : rattacher une feuille du fichier à une table SIAMOIS ; rattacher une colonne du fichier à un
  champ de cette table ; plusieurs feuilles pour une même table, avec des noms de colonnes différents d'une feuille à
  l'autre.
- Hors périmètre : constantes, concaténations, listes, jointures, filtres par type, règles de valeur (table de
  correspondance « valeur du fichier → libellé du thésaurus »), ajout d'un champ que l'import ne lit pas. Le contenu de
  l'import (colonnes lues, seeders) reste fixé par `ImportSchema` ; un modèle ne peut que renommer.
- Les valeurs de liste restent résolues par libellé dans le thésaurus du projet, comme sans modèle.
- Les colonnes `champ:` des champs additionnels ([import-champs-additionnels.md](import-champs-additionnels.md)) ne
  sont pas encore implémentées. Le format les accueillerait sans changement de schéma.

Un modèle est équivalent à une feuille `_meta` : une ligne de `_meta` (table, feuille, colonne, champ) est une
correspondance du modèle. Le passage de l'un à l'autre se fait sans perte.

## 2. Le format

C'est le JSON du mapping v3, **lu à l'envers de l'export** : ici les sources sont les feuilles du fichier de la
personne, et la cible est le format d'import de SIAMOIS.

| Élément du langage | Dans un modèle d'import |
|---|---|
| `sources` | les feuilles du fichier : `{"kind":"TABLE","name":"Contextes"}` |
| `root_connections` | `target_root` = la table SIAMOIS, par son libellé (« Unité d'enregistrement ») ; `source_topterm` = la feuille qui l'alimente. Plusieurs feuilles pour une table = plusieurs connexions vers la même racine |
| `schema_target` | les colonnes SIAMOIS concernées, sous leur en-tête par défaut (« Identifiant », « Nature »…) |
| `fields` | `{"target":"Unité d'enregistrement.Nature","source":"Contextes_1","field":"Matériau"}` : le champ est le nom de la colonne **dans le fichier** |

```json
{
  "version": 3, "id": "uuid", "templateVersion": "1.0.0", "name": "Fichier Chartres",
  "sources": { "Contextes_1": {"kind": "TABLE", "name": "Contextes"} },
  "root_connections": [{"target_root": "Unité d'enregistrement", "source_topterm": "Contextes_1"}],
  "schema_target": {
    "Unité d'enregistrement.Identifiant": {"type": "text"},
    "Unité d'enregistrement.Nature":      {"type": "text"}
  },
  "fields": [
    {"target": "Unité d'enregistrement.Identifiant", "source": "Contextes_1", "field": "Couche"},
    {"target": "Unité d'enregistrement.Nature",      "source": "Contextes_1", "field": "Matériau"}
  ]
}
```

Règles :

- Les tables acceptées sont celles d'un import de projet : Lieu, Relations entre lieux, Unité d'enregistrement,
  Relations entre UE, Stratigraphie, Mobilier, Phase, Contenant, Document, Étude. Les noms de table et de colonne sont tolérants sur la casse et
  les accents (`ImportSchema.tableIdOf`, `columnKey`).
- Les colonnes cibles sont celles de `ImportSchema.EXPECTED_COLUMNS` pour la table. Les colonnes Institution et Projet
  ne sont pas proposées : elles sont ignorées dans un import de projet.
- **Une feuille déclarée sans colonne** est valide : elle dit seulement que cette feuille alimente cette table, ses
  colonnes étant reconnues par leur nom habituel (une ligne `_meta` sans colonne).
- **Les colonnes non citées** restent reconnues par leur nom habituel : le modèle ne fait que surcharger.
- Une règle peut viser une source précise, quand le nom de colonne diffère d'une feuille du fichier à l'autre.
- Sont rejetés, comme dans toute la grammaire, les clés inconnues ; et, par le contrôle propre à l'import, les sources
  qui ne sont pas des feuilles de fichier, les tables et colonnes inconnues, et tout ce qui n'est pas un mapping direct
  (`constant` hors type par défaut, `concat`, `list`, jointure, chemin).
- La direction ne s'écrit pas dans le JSON : un modèle d'import est un modèle dont toutes les sources sont des
  feuilles de fichier. Un JSON d'export est donc refusé à l'import d'un modèle, et inversement par le contrôle de
  l'export (`ExportTemplateChecker` rejette les sources `TABLE`).

Le même fichier peut servir à ShareQ3, qui lit les sources `TABLE` et les champs nommés (cœur commun du langage).

### Type par défaut d'une feuille

Une feuille peut donner un type à ses lignes qui n'en ont pas (par exemple une feuille `prelevement` lue dans Mobilier).
Tables concernées : Lieu, Unité d'enregistrement, Mobilier, Phase. Une ligne qui porte son propre type le garde.

- Écran d'import : champ « Type par défaut » à côté de la table de la feuille.
- Modèle JSON : cible `"<Table>.Type par défaut"` avec `"constant": "Prélèvement"` ; c'est la seule valeur fixe acceptée.
- Feuille `_meta` : une ligne avec la table, la feuille, `Champ dans SIAMOIS` = `Type` et la colonne `Valeur fixe`.

La valeur est le libellé du concept ; `SheetTypeFiller` l'écrit dans le classeur en mémoire avant les parseurs.

### Contenants

- Table **Contenants** (feuille `Contenants`) : `Identifiant` (obligatoire) et `Type`.
- Colonne **Contenants** du Mobilier : un ou plusieurs identifiants séparés par `&` ou `;`.
- Un contenant cité sans ligne dans la feuille Contenants est créé avec son seul identifiant.
- Un mobilier présent sur plusieurs lignes est rattaché à tous les contenants cités. Une cellule vide ne détache rien ;
  une cellule remplie remplace les contenants du mobilier.

### Champs du projet

Une colonne peut aussi aller dans un champ système ou additionnel configuré dans le projet (UE, Mobilier, Phase,
Contenant, Document, Étude). Le champ est désigné par son concept, `@thesaurus/concept` : c'est la clé à l'écran, dans
`_meta` (`Champ dans SIAMOIS`) et la cible dans un modèle. Un champ sans concept n'est pas proposé.

Les valeurs sont écrites après la création des fiches, par `ImportFieldValuesWriter`, via `FieldAnswerPatchService`
(mêmes règles que la fiche). Pris en charge : texte, nombre, date, oui/non, termes (plusieurs : `&` ou `;`), mesure
(dans l'unité choisie sur la colonne, à défaut celle du champ ; l'unité doit être proposée par le champ, et le
modèle la garde sous `unit`). Pas encore : personnes et liens vers d'autres fiches. Une valeur non écrite est signalée dans
le résumé de l'import sans l'interrompre.

### Fiche projet

La table « Projet » met à jour le projet dans lequel l'import est lancé, à partir d'une seule ligne (sinon rien n'est
modifié). Une cellule remplie remplace la valeur, une cellule vide la conserve, l'identifiant ne change jamais.
Colonnes : Intitulé, Type, Code OA, Début et Fin de terrain, Périodes, Sujets, Responsable scientifique,
Structure de rattachement, Informations complémentaires.

### Découper, réunir, lister

Réglés à l'écran d'import et gardés dans les modèles, jamais dans `_meta`.

- **Découper** : une colonne coupée sur un séparateur, chaque partie vers un champ ; la dernière prend le reste. Un séparateur `,|&` coupe au premier de `,` ou `&`. Avec un seul champ, seule la première partie est gardée.
- **Réunir** : plusieurs colonnes dirigées vers le même champ sont mises bout à bout.
- **Liste** : le séparateur des valeurs d'une colonne, pour un champ qui en accepte plusieurs.

Pour une colonne de personnes (Collecteurs (nom et prénom), Auteurs, Contributeurs, Responsables), le séparateur est
celui entre le nom et le prénom, nom d'abord (`&` par défaut) ; les personnes sont séparées par `|` ou `;`.

La matière, la classe et l'attribution chronologique prennent plusieurs valeurs : leur colonne se règle en liste (ex.
séparateur `&`). Les parcelles d'un mobilier se désignent par le nom du lieu, qui est créé s'il manque ; plusieurs
parcelles se séparent par `;` (un nom comme `AP & 24` contient déjà un `&`).

Un champ reçoit soit des colonnes entières, soit des parties découpées : s'il a les deux, les parties sont ignorées.
Dans le JSON : `split` (`separator`, `part`), `concat` et `list`. Application : `ColumnRuleApplier`.

## 3. Code

| Rôle | Classe |
|---|---|
| Lecture et écriture du JSON (partagées avec l'export) | `ExportTemplateJson`, `ExportTemplateDefinition` |
| Contrôle d'un modèle d'import, conversions modèle ⇄ mapping, modèle livré | `infrastructure.dataimport.ImportTemplateMapper` |
| Mapping lu par les parseurs | `SheetMetadata` (table → feuilles, feuille → en-tête normalisé → clé interne) |
| Entité, repository, DTO | `ImportTemplate`, `ImportTemplateRepository`, `ImportTemplateDTO` |
| Cycle de vie par institution | `domain.services.dataimport.ImportTemplateService` |
| Choix proposés à l'écran d'import | `ImportTemplateCatalog` |
| Gestion dans les paramètres | `ui.bean.settings.importtemplate.ImportTemplatesSettingsBean`, `importTemplates.xhtml` |
| Import et corrections à l'écran d'import | `ProjectUploadSettingsBean`, `projectUploadSettings.xhtml` |
| Table | `import_template` (migration `2026-12-17-1`) |

`ImportTemplateMapper` :

- `check(definition)` : problèmes d'un modèle, chacun préfixé de son emplacement. `check(definition, true)` accepte un
  brouillon (table sans feuille, colonne sans mapping).
- `toSheetMetadata(definition)` : le mapping que lisent déjà les parseurs. Aucun parseur n'a changé.
- `fromSheetMetadata(meta, colonnes du fichier, id, nom, version)` : le chemin inverse. Les colonnes sont écrites sous leur
  en-tête d'origine (casse et accents), les feuilles du modèle absentes du fichier sont ignorées.
- `exactMapping(feuilles→tables, colonnes→champs, colonnes du fichier, feuilles changées de table)` : le mapping composé à
  l'écran, complet : il fait foi tel quel (`SheetMetadata.exact`), sans complément par les noms habituels ; une colonne sans
  champ reçoit `ImportSchema.IGNORED_COLUMN` pour ne pas être lue.
- `autoRecognize`, `assignableFields` : les colonnes reconnues par leur nom habituel, les champs proposés dans les menus.
- `standardTemplate()` : le modèle « SIAMOIS standard ».

## 4. Stockage

La table `import_template` a la forme de `export_template`, sans projet de référence (un mapping de colonnes n'en a pas
besoin) :

- colonnes locales : institution, auteur, dates, `published` ;
- `template_uuid`, `name`, `version` : copies de la définition, pour lister sans parser, resynchronisées à chaque
  écriture ;
- `definition` (jsonb) : le JSON partageable.

Unicités : (institution, `template_uuid`) et (institution, nom, version).

`ImportTemplateService` reprend les règles de `ExportTemplateService` :

- **Lire** demande de voir les données de l'institution ; **écrire** demande la gestion des paramètres (instance ou
  organisation).
- Un modèle **publié** est en lecture seule. On ne fait que le dupliquer ou en faire une nouvelle version.
- Toute définition est vérifiée par `ImportTemplateMapper.check` avant d'être enregistrée ; la publication exige en
  plus un modèle complet (chaque table alimentée par une feuille, chaque colonne par une colonne du fichier).
- Un JSON importé dont l'identifiant global existe déjà dans l'institution est enregistré sous un nouvel identifiant.
- `findAll` ajoute à l'institution les modèles livrés s'ils manquent, publiés, et les remet à jour s'ils ont changé
  dans l'application : « SIAMOIS standard » et « Inventaire détaillé OA »
  (`src/main/resources/import-templates/inventaire-detaille-oa.json`).

## 5. Dans l'écran d'import d'un projet

Tout se passe **après** le chargement du fichier, dans la section « Correspondances » (détail pour l'utilisateur dans
[format-import-projet.md](format-import-projet.md)) :

- **Choisir le mapping** : en haut de la section, une liste propose le mapping du fichier (sa feuille `_meta`, sinon la
  détection automatique : `ImportResult.fileHasMeta` distingue les deux) et les modèles de l'institution. Changer de choix
  relit le fichier (`onMappingSourceChange`, à partir des octets gardés) avec `ImportTemplateCatalog.metadataOf`. Si la
  personne ne peut pas lire les modèles, la liste n'a que le choix du fichier.
- **Corriger** : chaque feuille a un menu de table, chaque colonne un menu de champ (`sheetTables`, `columnFields` dans le
  bean, initialisés depuis l'analyse). « Appliquer » construit `ImportTemplateMapper.exactMapping` et relit le fichier avec.
- **Enregistrer** : proposé dès la première modification (si elle n'est pas appliquée, c'est ce que montrent les menus qui est enregistré, puis relu). Des modifications non enregistrées (`isDirty`) demandent confirmation avant de changer de mapping (dialogue) ou de quitter la page (`beforeunload`, texte du navigateur). Selon le mapping de départ (`SaveMode`) : `NEW`
  (nouveau modèle, `importJson`), `NEW_VERSION` (modèle publié : même nom, version suivante, nouvel identifiant global,
  `importJson`) ou `UPDATE` (brouillon : `updateDefinition`, identifiant inchangé, nom et version modifiables). Le modèle
  enregistré est sélectionné.
- **Disposition** : la page tient dans l'écran. En haut, fixes : exemple, documentation, fichier chargé, retour et
  import sur une ligne ; la barre du mapping (choix, nom, version, enregistrement : bouton double « Enregistrer / nouvelle version » pour un
  brouillon) ; la ligne « Appliquer ». Seules les sections Correspondances et Validation défilent. L'import est désactivé
  tant que des modifications ne sont pas appliquées.
- **État de l'interface** : le panneau ouvert ou fermé, les feuilles ouvertes ou fermées et l'onglet de validation sont gardés
  **dans le bean** (`mappingOpenChoice`, `sheetOpenChoices`, `validationTab`) ; par défaut, la section Correspondances est ouverte et les feuilles repliées. Les bascules sont des appels ajax, pas du JavaScript
  local : rafraîchir un panneau ne replie ni n'ouvre rien.

Limites de cette version :

- les colonnes « non lues » et les feuilles sans table ne s'écrivent pas dans un modèle (il ne cite que ce qui est lu) ;
  rechargées depuis le modèle, elles retrouvent leur lecture par nom habituel ;
- quand on change la table d'une feuille, ses colonnes sont reconnues par leurs noms habituels après « Appliquer » ; leurs
  menus ne sont modifiables qu'ensuite ;
- les alias de colonnes sont indexés par le nom exact de la feuille ; un modèle qui écrirait `contextes` pour une feuille
  `Contextes` perdrait ses alias (la même limite existe pour la `_meta`).

## 6. Dans les paramètres

*Paramètres → Services → Modèles d'import* (`/settings/import-templates`) liste les modèles de l'institution : nom,
version, état, date. On peut importer un JSON, télécharger celui d'un modèle, renommer et publier un brouillon, dupliquer
(« X (copie) », en brouillon), supprimer. Cet écran ne **modifie pas le contenu** d'un modèle : un modèle se construit
depuis l'écran d'import, là où le fichier, donc ses vrais noms de feuilles et de colonnes, est sous les yeux.

## 7. Décisions et points ouverts

Décisions :

- Table séparée de `export_template`, et service séparé : pas de colonne de direction ni de renommage de l'existant.
  Le codec JSON et le modèle en mémoire sont partagés.
- Le choix de la personne l'emporte sur la `_meta` du fichier, mais le choix par défaut est celui du fichier.
- Les modèles sont par institution, pas par projet.
- L'édition se fait à l'import, pas dans les paramètres.

Points ouverts :

- Persister dans un modèle les colonnes explicitement ignorées.
- Colonnes `champ:` des champs additionnels, et import en portée institution (ALL), absents de l'écran de projet.
- Règles de valeur (table de correspondance vers le thésaurus) : un chantier à part, comme pour l'export.
- Le nom de la feuille dans les alias est sensible à la casse (voir §5).

### Où un terme est cherché

Dans la liste réglée sur le champ, comme sur la fiche : celle du type de la ligne dans le projet, sinon celle du champ
dans le projet. Sans réglage, là où son code de champ est lu (projet, puis organisation).

