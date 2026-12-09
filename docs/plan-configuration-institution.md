# Plan — configuration au niveau institution

Statut : à valider, rien n'est implémenté.

## 1. Objectif

- L'institution configure les tables qui lui appartiennent : **projets** et **lieux**.
- Pour la configuration interne des projets : **le modèle porte le contenu, le type de projet porte les règles.**
  On produit un modèle depuis l'écran de configuration d'un projet (« Sauvegarder comme modèle de projet »), puis
  l'institution dit, par type de projet, quels modèles sont proposés et ce que le projet a le droit de changer.

## 2. Règles

### 2.1 Réglages par type de projet

| Réglage | Défaut | Effet quand il vaut « non » |
|---|---|---|
| Modèles proposés (un ou plusieurs) | aucun | — (liste, pas un oui/non) |
| Autre modèle autorisé | oui | seuls les modèles proposés peuvent être choisis |
| Ajout de types | oui | aucun autre type que ceux apportés par le modèle |
| Ajout de champs | oui | aucun champ en plus de ceux du modèle |
| Retrait | oui | un type ou un champ du modèle ne peut pas être retiré ni désactivé, un champ obligatoire le reste |
| Modification des vocabulaires | oui | les sources des listes ne changent pas |

- Un réglage **par défaut** sert aux types non réglés et aux projets sans type.
- Un réglage posé sur un type couvre ses sous-types ; le plus proche en remontant le thésaurus l'emporte.
- Un seul réglage s'applique à un projet, sans fusion avec le réglage par défaut.
- Les verrous portent sur **tout** ce que le modèle apporte, ou sur rien. Pas d'imposition champ par champ, ni de
  vocabulaire par champ, dans cette version.
- Un projet peut toujours durcir (rendre un champ obligatoire). Disposition, largeur et groupes restent libres.

### 2.2 Précisions

- « Ajout de champs » couvre aussi la réactivation d'un champ désactivé dans le modèle et les mesures libres ajoutées
  sur une fiche (`OnTheFlyFieldService.add`).
- « Ajout de types » : la liste est exacte, un descendant d'un type autorisé n'est pas autorisé. Elle restreint aussi
  **le choix du type sur la fiche** (saisie, API, import), car une fiche peut aujourd'hui porter un type non
  configuré.
- Avec « Retrait » à « non », une règle conditionnelle du projet ne peut pas masquer un champ du modèle.
- Un modèle sans contenu (modèle vide) avec « Ajout de types » ou « Ajout de champs » à « non » donnerait un projet
  inutilisable : la combinaison est refusée.
- Le changement de type d'un projet est refusé quand l'ancien et le nouveau type n'ont pas les mêmes réglages. Un
  administrateur de l'institution peut le faire, et les nouveaux réglages sont alors appliqués au projet.

### 2.3 Portée dans le temps

- Changer un réglage ou un modèle ne touche **aucun** projet existant.
- Les réglages sont **copiés** sur le projet à sa création.
- Projets et lieux font exception : leur configuration est celle de l'institution, elle s'applique tout de suite.

## 3. Existant

| Élément | État |
|---|---|
| Modèles de projet (`ProjectTemplateApplier`) | défaut, vide, collection, Chartres, Kition, copie d'un projet |
| `FieldFormConfig.isInstitutionLocked` | existe, respecté par une partie des écritures, jamais mis à `true` |
| `FormConfig` (institution + projet facultatif) | une configuration sans projet est représentable ; utilisée par `PROJECT` pour la numérotation |
| `ConfigurableTable` | pas d'entrée pour les lieux |
| `form-layouts/*.json` | pas de disposition initiale pour les projets ni les lieux (formulaires codés en Java) |
| Suppression d'un type configuré | n'existe pas (seulement avec le projet entier) |
| `uk_form_config_scope` | ne protège pas les lignes sans projet (NULL distincts en PostgreSQL) |
| Règles de relations | niveau institution déjà présent, **hérité en direct** |

## 4. Modèle de données

| Objet | Contenu |
|---|---|
| Nouvelle table de réglages | institution, concept du type de projet (nul = défaut), les cinq oui/non |
| Nouvelle table des modèles proposés | réglage, identifiant de modèle (intégré, sauvegardé ou `project:<id>`) |
| Nouvelle table des modèles | institution, nom, description |
| Configurations, thésaurus du projet, règles de relations | peuvent appartenir à un modèle au lieu d'un projet |
| Projet | copie des quatre oui/non qui concernent sa configuration |
| `form_config` | nouvelle colonne `is_institution_locked` : le type vient du modèle |
| `field_form_config` | `is_institution_locked` : le champ vient du modèle |

- Les marques sur les lignes distinguent ce qu'apporte le modèle de ce que le projet ajoute ensuite. Elles ne
  bloquent rien à elles seules : ce sont les oui/non copiés sur le projet qui décident.
- La garde actuelle sur `isInstitutionLocked` bloque aussi le durcissement : à ajuster.
- Index uniques partiels : un réglage par (institution, type), y compris le défaut.
- Tables auditées : ajouter les colonnes aux tables d'audit.

## 5. Lots

### Lot 1 — Configurer les tables Projets et Lieux au niveau institution

#### 1a — Table Projets

- Introduire une portée de configuration (institution, ou projet) à la place de `projectId` dans
  `TableFieldConfigService`, `FormLayoutService` et `EffectiveFormResolver`.
- Réutiliser `projectTablesSettings.xhtml` / `ProjectTableFieldSettingsBean` avec la portée en paramètre ; en extraire
  d'abord ce qui dépend du projet (thésaurus, relations, numérotation).
- Disposition initiale `PROJECT.json`, fiche et API, stockage des réponses aux champs additionnels, import.
- La numérotation actuelle (`ProjectIdentifierService`) devient la configuration par défaut de la table.
- Index uniques partiels sur `form_config` sans projet, après dédoublonnage des lignes `PROJECT`.

#### 1b — Table Lieux

- `ConfigurableTable.LIEU` (type `SIASU.TYPE`), portée institution seulement.
- Disposition initiale `LIEU.json`, fiche, API, réponses additionnelles, import, export.
- Vérifier chaque `switch` sur `ConfigurableTable`.

### Lot 2 — Réglages par type de projet

- Tables du §4 et écran institution : le réglage par défaut, puis les types réglés.
- Assistant de création : ne proposer que les modèles permis par le type choisi, annoncer les restrictions avant
  validation.
- Application : une seule étape après le modèle, dans `ActionUnitService.applyTemplate`. Elle copie les réglages sur
  le projet et marque les lignes apportées par le modèle.
  - `ProjectCopyTemplateApplier` ne doit pas reprendre les réglages ni les marques du projet source.
  - Le modèle par défaut s'applique après commit : l'étape doit être rejouable, et son échec visible sur le projet.
- Changement de type d'un projet (§2.2).
- En attendant le lot 4, les modèles proposés sont les modèles existants (intégrés ou copie d'un projet).

### Lot 3 — Faire respecter les réglages

Un seul composant répond « ce projet a-t-il le droit de… », appelé par les services. L'écran ne fait que le refléter.

| Écriture | Réglage |
|---|---|
| `setFieldActive`, `setFieldMandatory`, `deleteAdditionalField`, `updateField` | retrait |
| `saveRules`, `saveDefault`, `saveUnits` | retrait (pas de masquage) |
| `createField`, `addExistingField`, champs de relation (`RelationFieldSettingsService`) | ajout de champs |
| `OnTheFlyFieldService.add` | ajout de champs |
| `addConfiguration`, `createOrGetFormConfig` | ajout de types |
| choix du type d'une fiche : API, import (`OOXMLImportService`), duplication | ajout de types |
| `FieldConfigurationService`, thésaurus du projet | vocabulaires |

- `createOrGetFormConfig` est aussi appelé en enregistrant des réponses : ne pas bloquer l'enregistrement d'une fiche
  existante.
- Erreurs explicites, reprises dans le rapport d'import.
- Écran projet : cadenas et actions désactivées, avec la mention « imposé par l'institution ».

Les lots 2 et 3 sont à livrer **ensemble** : un verrou affiché mais contournable est pire qu'aucun verrou.

### Lot 4 — « Sauvegarder comme modèle de projet »

- Action sur l'écran de configuration des tables et champs d'un projet, réservée aux administrateurs de l'institution.
- Elle photographie la configuration, sans aucune donnée : ce que copie déjà `ProjectCopyTemplateApplier` (types,
  champs, groupes, états des listes, numérotation, thésaurus du projet, règles de relations).
- Un modèle a un nom et une description. Il n'est pas un projet et n'apparaît dans aucune liste de projets.
- Pas d'éditeur de modèle : pour le faire évoluer, on crée ou on reprend un projet, on l'ajuste, puis on
  **remplace** le modèle. Les projets déjà créés ne bougent pas.
- Écran institution : liste des modèles, renommer, supprimer (refusé tant qu'un réglage le propose).
- Les modèles s'ajoutent à la liste existante à la création d'un projet.
- Fini quand : un projet créé depuis un modèle a la même configuration que le projet d'origine, même après
  modification ou suppression de celui-ci.

## 6. Ordre et risques

Les lots se font dans l'ordre. Dans le lot 1, les projets passent avant les lieux. Les lots 2 et 3 sont livrés
ensemble.

| Risque | Parade |
|---|---|
| Un chemin d'écriture oublié contourne un verrou | composant unique, un test par ligne du tableau du lot 3 |
| Relations héritées en direct, le reste copié | le dire sur l'écran institution |
| Un projet fermé bloqué en cours de chantier | tout ouvert par défaut ; un administrateur peut rouvrir les réglages d'un projet |
| Lieux et projets partent de formulaires codés en Java | 1a d'abord, chiffrer les lieux (1b) après |

## 7. Plus tard, si le besoin apparaît

- Imposer champ par champ, en marquant des champs dans le modèle.
- Verrou de vocabulaire par champ.
- Reporter une évolution de modèle sur les projets existants, avec aperçu.
