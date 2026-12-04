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
  Relations entre UE, Stratigraphie, Mobilier, Phase. Les noms de table et de colonne sont tolérants sur la casse et
  les accents (`ImportSchema.tableIdOf`, `columnKey`).
- Les colonnes cibles sont celles de `ImportSchema.EXPECTED_COLUMNS` pour la table. Les colonnes Institution et Projet
  ne sont pas proposées : elles sont ignorées dans un import de projet.
- **Une feuille déclarée sans colonne** est valide : elle dit seulement que cette feuille alimente cette table, ses
  colonnes étant reconnues par leur nom habituel (une ligne `_meta` sans colonne).
- **Les colonnes non citées** restent reconnues par leur nom habituel : le modèle ne fait que surcharger.
- Une règle peut viser une source précise, quand le nom de colonne diffère d'une feuille du fichier à l'autre.
- Sont rejetés, comme dans toute la grammaire, les clés inconnues ; et, par le contrôle propre à l'import, les sources
  qui ne sont pas des feuilles de fichier, les tables et colonnes inconnues, et tout ce qui n'est pas un mapping direct
  (`constant`, `concat`, `list`, jointure, chemin).
- La direction ne s'écrit pas dans le JSON : un modèle d'import est un modèle dont toutes les sources sont des
  feuilles de fichier. Un JSON d'export est donc refusé à l'import d'un modèle, et inversement par le contrôle de
  l'export (`ExportTemplateChecker` rejette les sources `TABLE`).

Le même fichier peut servir à ShareQ3, qui lit les sources `TABLE` et les champs nommés (cœur commun du langage).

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
- `fromSheetMetadata(meta, colonnes du fichier, id, nom)` : le chemin inverse. Les colonnes sont écrites sous leur
  en-tête d'origine (casse et accents), les feuilles du modèle absentes du fichier sont ignorées.
- `withEdits(base, feuilles, colonnes)` : ajoute des corrections à un mapping sans le modifier.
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
- `findAll` ajoute à l'institution le modèle livré « SIAMOIS standard » s'il manque, publié, et le remet à jour s'il a
  changé dans l'application.

## 5. Dans l'écran d'import d'un projet

**Choisir le mapping, avant de charger le fichier.** Une liste propose :

- *Celui du fichier* (par défaut) : sa feuille `_meta`, sinon les noms par défaut. C'est le comportement d'avant.
- *Modèle : …* : un modèle de l'institution. Son mapping **remplace** la `_meta` du fichier. Les tables qu'il ne cite
  pas restent trouvées par leurs noms habituels. Si la personne ne peut pas lire les modèles de l'institution, la liste
  est vide et l'import reste possible avec le mapping du fichier.

**Corriger le mapping, une fois le fichier chargé.** Le panneau « Correspondances » s'ouvre quand il reste des feuilles
ou des colonnes non reconnues :

- une feuille non reconnue propose un menu « cette feuille alimente la table… » ;
- une colonne non reconnue d'une feuille reconnue propose un menu des champs de la table ;
- « **Appliquer les corrections** » relit le fichier avec ces corrections ajoutées au mapping courant (même barre de
  progression que le chargement) ; les octets du fichier sont gardés pour cela.

**Enregistrer.** « Enregistrer comme modèle » écrit le mapping avec lequel le fichier a été lu (celui du fichier, du
modèle choisi, avec les corrections) dans un nouveau modèle, sous un nom donné, et le sélectionne.

Limites de cette version :

- seules les feuilles et colonnes **non reconnues** se corrigent : une auto-détection erronée ne se réaffecte pas, et on
  ne peut pas « ignorer » une colonne ;
- une feuille non reconnue se corrige en deux temps : on choisit sa table et on applique, puis ses colonnes proposent
  des champs ;
- « Enregistrer » crée toujours un nouveau modèle, il ne met pas à jour celui qui est choisi ;
- les alias de colonnes sont indexés par le nom exact de la feuille ; un modèle qui écrirait `contextes` pour une
  feuille `Contextes` perdrait ses alias (la même limite existe pour la `_meta`).

## 6. Dans les paramètres

*Paramètres → Services → Modèles d'import* (`/settings/import-templates`) liste les modèles de l'institution : nom,
version, état, date. On peut importer un JSON, télécharger celui d'un modèle, renommer et publier un brouillon, dupliquer
(« X (copie) », en brouillon), supprimer. Cet écran ne **modifie pas le contenu** d'un modèle : un modèle se construit
depuis l'écran d'import, là où le fichier, donc ses vrais noms de feuilles et de colonnes, est sous les yeux.

## 7. Décisions et points ouverts

Décisions :

- Table séparée de `export_template`, et service séparé : pas de colonne de direction ni de renommage de l'existant.
  Le codec JSON et le modèle en mémoire sont partagés.
- Le choix de la personne l'emporte sur la `_meta` du fichier.
- Les modèles sont par institution, pas par projet.
- L'édition se fait à l'import, pas dans les paramètres.

Points ouverts :

- Réaffecter ou ignorer une colonne déjà reconnue ; mettre à jour un modèle existant depuis l'écran d'import.
- Colonnes `champ:` des champs additionnels, et import en portée institution (ALL), absents de l'écran de projet.
- Règles de valeur (table de correspondance vers le thésaurus) : un chantier à part, comme pour l'export.
- Le nom de la feuille dans les alias est sensible à la casse (voir §5).
