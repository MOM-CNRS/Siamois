# Modèle des relations — système cible

Comment Siamois relie ses entités entre elles, et ce que deviennent les tables de relation actuelles.

> **Statut (03/12/2026) : modèle implémenté et fusionné dans `main`.** Conception révisée le 26/11/2026 (modèle
> minimal, identité globale et règles par projet). Sont livrés : définitions, règles par portée, liens polymorphes,
> contrôles et API (PR MOM-CNRS/Siamois#910) ; la bascule de la stratigraphie sur `relation_link`, l'ancienne table
> supprimée (§6) ; l'écran de configuration dans le tiroir de champ d'un projet et l'éditeur des champs relation sur
> les fiches (§4.5) ; la vue en boîtes des relations d'une UE (PR MOM-CNRS/Siamois#913) et la stratigraphie du projet
> (PR MOM-CNRS/Siamois#914 à #916). **Lot 1 en cours (03/12/2026)** : livrés sur la branche `feat/relations-lot1`
> les liens entre deux projets et vers des lieux (portée institution, règle `cross_project`, §3.5), l'objet `link`
> des valeurs et l'écriture d'un champ relation depuis la fiche (`add`, `update`, `remove`, `values`, §3.7), et la
> suppression des groupes de mobilier (§7). Le type `RELATION` unique et `field.relation` sont livrés, serveur et front
> (§3.7). **La reprise des champs additionnels (1.C) est sans objet** : sur une copie de la base de production, les
> tables de réponses vers des projets ou des lieux sont vides et ces types de champ ne se créent plus (§7). **Pas
> encore implémentés** : la configuration des relations au niveau de l'institution (lieux, règles d'institution
> validées contre les liens sans projet), renvoyée à un lot séparé ; la montée de révision des deux fiches à chaque
> écriture de lien, renvoyée au lot « audit » ; et la migration des tables hiérarchiques (lot 2). Cette conception remplace la version du 25/11/2026 (pivot
> d'entités, prédicats, catalogue de règles) et celle du 14/10/2026 (trois familles, une FK par type d'entité dans
> `relation_link`), dont la branche `feat/relation-link` n'a fourni que des morceaux de code. Points ouverts en §10.

## 1. Principe

Objectif de fond : un cœur générique, avec l'archéologie comme module, pour pouvoir sortir Siamois de
l'archéologie. Le modèle reste volontairement simple :

- **un champ est soit un attribut, soit une relation** ;
- une **définition de relation** donne l'**identité** d'une relation : ses deux champs, un par côté, et ce qui fixe
  le sens des liens enregistrés. Elle est globale (§3.2) ;
- ses **règles** (types acceptés, boucles, choix unique, exclusions, miroirs, formulaire du lien) sont des valeurs
  par défaut copiées dans chaque projet, comme la configuration des fiches, et modifiables par projet (§3.3) ;
- une **table de liens unique**, `relation_link`, **polymorphe** : chaque extrémité est désignée par son type et son
  identifiant (§3.5).

Pas de table pivot d'entités. Elle ne servirait qu'à donner de vraies clés étrangères aux liens ; l'intégrité est tenue
autrement (§3.5). Les types non archéologiques partageront plus tard **une seule** table « autre », que le lien
polymorphe couvre directement. Si un pivot devient utile, la migration de `relation_link` sera mécanique (deux
colonnes remplies par jointure sur le type et l'identifiant).

Restent **hors** de ce mécanisme : les liens vers des concepts et des personnes, les tables hiérarchiques actuelles
(migrées plus tard, §7) et les tables de configuration (§9).

Une première relation système vers les lieux existe (changelog `2026-12-18-2`) : les **parcelles d'un mobilier**
(champ -440, miroir -441 sur le lieu, placé sur aucun formulaire), simple, à plusieurs valeurs.

## 2. Quatre niveaux de configuration

| Niveau | Porte | Portée |
|---|---|---|
| le champ (`custom_field`) | **une face** : libellé, type « relation » | global |
| la **définition de relation** | **l'identité** : ses deux champs, simple ou complexe, symétrique, hiérarchique, champ qualificatif | **globale, une par paire de champs, fixe** |
| les **règles de la relation** | types acceptés de chaque côté, interdire les boucles, choix unique ou multiple de chaque côté, exclusions, paires miroir, formulaire du lien | **défaut de la plateforme, puis institution, puis projet**, comme les fiches |
| la configuration de formulaire (`field_form_config`) | **une face dans un formulaire** : actif, obligatoire, position, largeur | par institution ou projet, et par type |

**Pourquoi ce découpage.** Ce qui est dans la définition fixe le sens des liens enregistrés : les liens pointent vers
elle, une relation symétrique range ses paires, le qualificatif est stocké sur le lien. Le changer d'un projet à
l'autre rendrait les liens incomparables entre projets. Le reste ne fait que contrôler la saisie. Comme **un lien relie
toujours deux fiches de la même institution** (§3.5), un lien entre deux fiches d'un même projet obéit aux règles de
son projet : des règles différentes d'un projet à l'autre ne se contredisent jamais. Un lien qui n'a pas de projet
(entre deux projets, ou vers un lieu) obéit aux règles de son institution, ou à défaut à celles de la plateforme.

Les règles ne peuvent pas vivre dans `field_form_config`, qui varie par type : les liens d'une relation obéissent aux
mêmes règles dans un projet, quel que soit le formulaire où on les saisit.

## 3. Champs relation et définitions

### 3.1 Attribut ou relation

Un champ de formulaire est soit un **attribut** (texte, nombre, concept…), soit une **relation** vers d'autres fiches.
Une relation est **simple** (un lien sans information en plus, hiérarchique ou non) ou **complexe** (chaque lien a son
propre formulaire : qualificatif, dates, commentaire…).

### 3.2 La définition : l'identité, globale

```
relation_definition (id, fk_source_field_id, fk_target_field_id,
                     kind (simple/complexe), is_symmetric, is_hierarchical,
                     fk_qualifier_field_id)
```

| Option | Effet |
|---|---|
| deux champs | un par côté ; une relation symétrique désigne le même champ des deux côtés. Un champ n'appartient qu'à une définition |
| simple ou complexe | une relation complexe a un qualificatif et, plus tard, un formulaire du lien |
| symétrique | la paire est rangée avant l'insertion (§3.5) |
| hiérarchique | la relation range les fiches en arbre ; force « interdire les boucles » dans toutes ses règles |
| champ qualificatif | pour une relation complexe : le champ de concept qui qualifie le lien, et dont la valeur est stockée sur le lien (§3.5) |

Ces options ne changent plus une fois que la définition a des liens.

### 3.3 Les règles : par défaut, puis par institution et par projet

```
relation_rule               (id, fk_relation_definition_id, fk_institution_id, fk_action_unit_id,
                             no_cycle, source_min/source_max, target_min/target_max)
relation_rule_kind          (fk_relation_rule_id, side, kind, fk_subtype_concept_id)
relation_rule_mirror_concept(fk_relation_rule_id, fk_concept_id, fk_mirror_concept_id)
relation_rule_exclusion     (fk_relation_rule_id, fk_excluded_definition_id)
```

| Règle | Effet |
|---|---|
| types acceptés de chaque côté | type d'entité et sous-type facultatif (UE/US, UE/Fait…), plusieurs par côté. Sans type, toute fiche (comme un pointeur non typé de Heurist) |
| cardinalité (de min à max) | réglée **de chaque côté** : un projet a une commune (1 à 1), une commune a plusieurs projets (0 à N). Le maximum est refusé à l'écriture ; le minimum est une indication pour les clients. « Choix unique » est le cas `max = 1` |
| interdire les boucles | pas de boucle dans les liens de la définition, dans le projet (§4.1) |
| exclusive avec | d'autres définitions : une même paire ne peut pas être liée par les deux (§4.2) |
| paires miroir | quel concept est le miroir de quel autre (§3.4) |

**Portée.** Un jeu de règles est rattaché à une définition et à une portée :

- **défaut de la plateforme** (institution et projet vides) : fourni par le système ou un module, pour les
  relations système ;
- **institution** (projet vide) ;
- **projet**.

Pour un lien, on lit les règles **du projet, sinon de son institution, sinon le défaut de la plateforme**. Un jeu de
règles est complet : on ne fusionne pas deux niveaux. Modifier les règles dans un projet qui n'a pas les siennes en
crée une copie, puis la modifie.

**Modèles de projet.** C'est le mécanisme des fiches (`ProjectCopyTemplateApplier`) : créer un projet depuis un projet
existant copie aussi ses règles ; le modèle « par défaut » ne copie rien, le projet lit les règles de son institution
ou le défaut de la plateforme. Les projets existants, qui n'ont pas de règles, lisent donc le défaut sans migration.

**Droits.** Les règles d'un projet ou d'une institution se modifient avec les droits de configuration actuels du projet
ou de l'institution. Le défaut de la plateforme se modifie par l'administrateur de la plateforme, et touche les projets
qui n'ont pas leurs propres règles. La définition elle-même ne se modifie plus une fois qu'elle a des liens.

Un champ s'utilise sur plusieurs types : le même champ « Postérieur à » est placé dans le formulaire des US et dans
celui des faits. Les types acceptés et les formulaires où le champ est placé doivent concorder : placer un champ sur
le formulaire d'un type non accepté déclenche un avertissement, et la configuration propose d'ajouter ce type.

**Parcours** : on crée et on modifie une définition **depuis la configuration d'un champ**. Dans le formulaire d'un
type, on ajoute un champ de type « relation » ; son côté accepte le type courant (et d'autres si on veut) ; on choisit
les types de l'autre côté, les options, et le champ de l'autre côté (existant ou créé). Ensuite, les deux champs mènent
à la même définition. L'écran de configuration est hors de cette itération : le backend expose ce parcours en API.

**Plus tard, si besoin** : des champs différents selon le type d'un même côté (« Postérieur (fait) »). Il suffira de
remplacer les deux champs de la définition par une table (définition, côté, type, champ) ; les liens pointent vers la
définition et ne changent pas.

### 3.4 Qualificatif et miroir

Sur une relation complexe, un attribut peut **qualifier** le lien (« recoupe ») ; sa valeur vue de l'autre fiche est
son **miroir** (« est recoupé par »).

- Le qualificatif est un champ de concept, désigné par la définition. Son vocabulaire vient d'une **branche** du
  thésaurus ; celui du miroir vient d'une **autre branche**. Le choix des listes suit le mécanisme actuel des
  vocabulaires de projet.
- La valeur est **stockée sur le lien** (`fk_qualifier_concept_id`), pas dans une réponse de formulaire : elle a le
  même sens dans tous les projets, elle est historisée avec le lien, et les listes et le graphe la lisent sans jointure.
- `relation_rule_mirror_concept` déclare quel concept est le miroir de quel autre. Une institution qui a son propre
  vocabulaire déclare ses propres paires.
- **On ne stocke que le qualificatif** ; le miroir s'en déduit toujours, donc les deux ne peuvent pas diverger.
- **Sans correspondance déclarée, le miroir est le même concept** (comme le terme inverse par défaut de Heurist).
- Choisir le miroir depuis la fiche d'en face (« est recoupé par ») enregistre son correspondant (« recoupe »).

### 3.5 Les liens

```
relation_link (id, fk_relation_definition_id,
               fk_institution_id,               -- NOT NULL : l'institution des deux fiches
               fk_action_unit_id,               -- le projet des deux fiches quand elles en partagent un, sinon NULL
               source_kind, source_id, target_kind, target_id,
               fk_qualifier_concept_id,         -- relation complexe : le qualificatif, vu de la source
               uncertain,                       -- NOT NULL, faux par défaut
               simple)                          -- copie de la définition, pour l'index d'unicité
```

- Le lien pointe vers la **définition**, pas vers un champ : les deux champs lisent les mêmes lignes, chacun par son
  côté. Le champ de l'autre côté est le « miroir » de la relation.
- **Polymorphe** : une extrémité est un couple (type, identifiant). Le service d'écriture vérifie que la fiche existe ;
  un **trigger AFTER DELETE** sur chaque table métier supprime les liens de la fiche supprimée (fonction unique dans
  `changelog/pgplsql/`, posée sur chaque table).
- **Toute relation peut être incertaine** (`uncertain` obligatoire).
- **Pas de doublon dans une définition** pour une relation simple. Un index partiel ne peut pas lire la définition :
  `relation_link` porte donc une copie `simple` (renseignée à l'écriture depuis la définition), et un **index unique
  partiel** (définition, source_kind, source_id, target_kind, target_id) `WHERE simple` garantit l'unicité en base,
  y compris entre deux écritures simultanées. Deux définitions différentes peuvent relier la même paire, sauf exclusion
  (§4.2). Une relation **complexe** accepte plusieurs liens entre les deux mêmes fiches, comme Heurist, mais pas deux fois avec le même qualificatif (contrôle applicatif).
- Relation symétrique : la paire est rangée (type, identifiant) croissant **avant l'insertion**, donc (A, B) et (B, A)
  donnent la même ligne et l'index ci-dessus attrape aussi le doublon inversé.
- **Plus tard**, les autres attributs d'un lien complexe (durée, commentaire) : un formulaire du lien configuré par
  portée comme les fiches, et des réponses ordinaires via une colonne `fk_relation_link_id` ajoutée à
  `form_config_answer`. Ce sont des ajouts de colonnes, sans migration des liens.
- `relation_link` est **audité** (Envers).
- **Même institution, implicitement** : les deux fiches appartiennent à la même institution (sinon refus). Le projet
  de chaque extrémité est résolu **par type**, en un seul endroit (`RelationEndpointResolver`) : UE, mobilier, phase,
  contenant, étude et document portent `fk_action_unit_id` ; un projet est son propre projet ; un lieu n'en a pas.
  - **Deux fiches du même projet** : le lien garde ce projet (`fk_action_unit_id`), qui désigne les règles à suivre
    (projet, puis institution, puis plateforme) et permet de vérifier une restriction de règles contre les liens des
    projets concernés sans jointure sur chaque table métier.
  - **Deux fiches de deux projets** : le lien n'a pas de projet. Il n'est accepté que si les règles de l'institution
    (à défaut de la plateforme) ont `cross_project` ; la règle est fausse par défaut et n'existe qu'à ces deux portées.
  - **Une fiche et un lieu** : le lien n'a pas de projet et n'a besoin d'aucune règle `cross_project`. Le droit
    d'écrire sur un lieu est celui de gérer les lieux de l'institution.
  - Un lien sans projet obéit aux règles de son institution, à défaut de la plateforme. Ses contrôles (boucle, choix
    unique, exclusion) se font sous un **verrou d'institution** au lieu du verrou de projet ; un lien de projet prend
    lui aussi ce verrou quand ses règles acceptent `cross_project`, puisqu'un chemin peut alors traverser des projets.
  - Les requêtes limitées à un projet (stratigraphie du projet, vérification d'une règle de projet) ignorent les liens
    sans projet. Vérifier une règle d'institution contre ses liens sans projet reste à faire.
- **Lecture** : un champ relation se lit comme les champs relation actuels (aperçu et total par fiche dans les listes,
  page des valeurs, filtre « a un lien vers » et tri par nombre de liens). Chaque côté lit les mêmes liens ; le
  qualificatif vu de la cible est son miroir dans les règles du projet du lien. Le format d'échange (lecture et
  écriture) est en §3.7.
- Un lien vers une fiche que l'utilisateur ne peut pas ouvrir reste visible ; l'ouvrir donne l'erreur que gère déjà le
  système de permissions.

### 3.6 Exemple : la stratigraphie en trois champs

```yaml
definition: ordre                        # identité, globale
  champ_source: "Postérieur à"          # placé sur les formulaires US et Fait
  champ_cible:  "Antérieur à"           # placé sur les formulaires US et Fait
  relation: complexe
  qualificatif: "Relation stratigraphique"
regles: ordre, défaut de la plateforme   # copiables et modifiables par institution ou projet
  types_source: [UE/US, UE/Fait]
  types_cible:  [UE/US, UE/Fait]
  interdire_les_boucles: true
  exclusive_avec: [synchronie]
  qualificatif:                          # branche « relation vers une unité antérieure »
    vocabulaire: [comble, coupe, recouvre, s'appuie sur]
    miroir:                              # branche « relation vers une unité postérieure »
      comble: est comblée par
      coupe: est coupée par
      recouvre: est recouverte par
      s'appuie sur: est appuyée par
      sur: sous
definition: synchronie
  champ_source: "Synchrone"
  champ_cible:  "Synchrone"              # symétrique
  relation: complexe                     # qualificatif facultatif : équivalent à, contemporain de…
regles: synchronie, défaut de la plateforme
  types_source: [UE/US, UE/Fait]
  types_cible:  [UE/US, UE/Fait]
  exclusive_avec: [ordre]
```

Sur l'UE 12, champ « Postérieur à », on ajoute l'UE 5 avec le qualificatif « recouvre » : une ligne (ordre, UE 12 →
UE 5, qualificatif = recouvre, incertain = non). La fiche de l'UE 12 affiche « recouvre UE 5 » ; celle de l'UE 5,
dans « Antérieur à », « est recouverte par UE 12 ».

Dans l'application actuelle, ces champs s'appellent autrement : « Postérieur à » est le champ système `-328`
« Antérieur » (sur une UE, les UE qui lui sont antérieures) et « Antérieur à » le `-329` « Postérieur ». Le qualificatif
est facultatif : un lien d'ordre sans qualificatif dit seulement « postérieur à » (docs/reprise-stratigraphie.md).

L'ordre se modélise comme **une seule relation avec qualificatif**, pas comme plusieurs relations « Recoupe »,
« Couvre »… : c'est ce qui permet au contrôle de boucle de voir toute la stratigraphie.

### 3.7 Contrat d'API (v1)

> **Décidé le 03/12/2026. Livré (branche `feat/relations-lot1`) : l'objet `link` des valeurs lues, `update`, et
> l'écriture d'un champ `RELATION` par le `PATCH` de la fiche (`RelationFieldWriter` → `RelationLinkService.apply`,
> mêmes contrôles que `/relation-links`). Livré aussi : le type `RELATION` unique à la place des cinq
> `SELECT_MULTIPLE_*` (`answerType` de lecture ; `field.relation` : `targetTypes`, `qualified`, `configurable`), et
> le front qui le lit. Pas encore livré : les révisions des deux fiches (renvoyées au lot « audit ») et la mise à jour du mobile.**
> Livré : `ResourceRef.qualifier` (stratigraphique) est retiré, `link` le remplace (`link.id`, `link.qualifier`,
> `link.uncertain`) ; `field.relation` porte `targetTypes`, `qualified`, `configurable`, `cardinality` (`min`, `max`
> absent = sans limite), `hierarchical` et `mirrorField`, résolus par `RelationFieldDescriber` d'après les règles du
> projet de la fiche (champ de relation, catalogue d'un type). La cardinalité est stockée dans la règle
> (`source_min`, `source_max`, `target_min`, `target_max`, changelog du 03/12/2026 qui remplace `source_unique` et
> `target_unique`) et réglée dans le tiroir de champ ; le maximum est refusé à l'écriture, le minimum est indicatif.
> Le front limite un champ relation à **une seule table cible** pour l'instant (le modèle en accepte plusieurs), et
> un champ qui ne relie qu'une table porte l'icône de cette table.**
> Mot d'ordre : simplicité pour les clients de l'API et homogénéité de
> l'API. On accepte **une rupture de lecture, faite une seule fois avant de figer la v1**, en même temps que la mise
> à jour du client mobile ; l'écriture reste compatible.

#### Aujourd'hui

- **Lecture** : toute relation est déjà une valeur multiple. Système (`RelationField`) ou configurable
  (`DefinitionRelation`), elle passe par `RelationSource` et sort en liste de `ResourceRef` avec `total`, `complete`
  et le lien vers la page des valeurs (`MultiValue`, ou `SelectManyFieldAnswer` sur le détail). Mais elle sort sous
  six `answerType` (`SELECT_MULTIPLE_RECORDING_UNIT`, `_PHASE`, `_CONTAINER`, `_SPECIMEN`, `_STRATIGRAPHY`,
  `RELATION`), et la stratigraphie décrit son lien dans un `qualifier` qui lui est propre (`role`, `position`,
  `conceptDirection`, `asynchronous`, `uncertain`, `linkId`). `RELATION` n'est pas déclaré parmi les sous-types de
  `FieldAnswer` : l'OpenAPI ne l'annonce pas.
- **Écriture** : deux modèles. Les parents et enfants d'UE et les champs référence personnalisés s'écrivent par le
  `PATCH` de la fiche (`answers` : `values`, `add`, `remove`, ids nus ou `ResourceRef` lus). La stratigraphie et
  les champs `RELATION` sont en lecture seule dans le `PATCH` et s'écrivent par `/relation-links`, un lien à la fois.

#### Cible : un seul type, le lien comme objet

**Tout champ qui pointe vers une autre fiche est de type `RELATION`.** Personnes et concepts restent des `SELECT_*` :
ce sont des attributs, pas des liens entre fiches.

- **Toujours une liste.** Le choix unique est une règle **par projet** (§3.3) : la forme d'une valeur ne peut pas en
  dépendre, sinon un même champ changerait de schéma d'un projet à l'autre. C'est une contrainte annoncée dans la
  description du champ.
- **Chaque valeur garde la forme `ResourceRef`** des autres champs à sélection, et ajoute un objet `link`. Un client
  qui lisait `values[].resourceId` continue de fonctionner.
- **La description du champ** (`field.relation`) donne ce qu'un éditeur générique doit savoir, selon les règles du
  projet de la fiche : types acceptés, qualifié ou non, choix unique, hiérarchique, champ miroir.

```json
"-12": {
  "answerType": "RELATION",
  "field": { "...": "...",
    "relation": { "targetTypes": ["recording-units"], "qualified": false,
                  "singleChoice": false, "hierarchical": true, "mirrorField": -13 } },
  "values": [
    { "resourceId": "57", "resourceType": "recording-units", "label": "UE 1003",
      "href": "/api/v1/recording-units/57",
      "link": { "id": 9001, "uncertain": false,
                "qualifier": { "resourceId": "812", "resourceType": "concepts", "label": "coupe" } } }
  ],
  "total": 1, "complete": true
}
```

Le `qualifier` stratigraphique disparaît : le champ (« Postérieur à », « Antérieur à », « Synchrone ») dit déjà de
quel côté on lit le lien, et le qualificatif affiché est celui du côté du champ (son miroir vu de la cible, §3.4).

#### Écriture : deux points d'entrée, une règle

| L'interface part de… | Écriture |
|---|---|
| **une fiche** : formulaire, mobile, édition en masse, création avec réponses | `PATCH` de la fiche, `answers` : `add`, `update`, `remove`, `values` |
| **un lien** : graphe, diagramme de Harris, liste des relations, détail d'un lien, plus tard son formulaire | `/relation-links` : `POST`, `PATCH /{id}`, `DELETE /{id}`, et un lot pour les vues |

Depuis une fiche :

```json
"-328": {
  "add":    [57, { "resourceType": "recording-units", "resourceId": "60",
                   "link": { "qualifier": 812, "uncertain": true } }],
  "update": [{ "link": { "id": 9001, "qualifier": 815 } }],
  "remove": [{ "link": { "id": 9002 } }, 31]
}
```

- **On écrit ce qu'on lit** : un item est un id nu ou la valeur reçue en lecture ; les clés en trop (`label`,
  `href`) sont ignorées. `resourceType` n'est obligatoire que si le champ accepte plusieurs types. Les ids nus et les
  anciens `fieldAnswers` du mobile restent acceptés.
- **`update`**, propre aux relations, modifie un lien sans changer son id ni couper son historique.
- **`remove`** retire par `link.id` quand l'item en a un, sinon par fiche cible (relation simple).
- **`values`** remplace toute la liste : un item avec `link.id` est gardé ou modifié, un item sans est créé, un lien
  absent est supprimé. Sur une liste tronquée (`complete: false`), seuls `add`, `update` et `remove` sont sûrs.
- Plus tard, le formulaire du lien s'écrit avec le même format, imbriqué : `link.answers: { "<fieldId>": AnswerInput }`.

Depuis un lien, `/relation-links` prend et rend **le même objet `link`** (`id`, `qualifier`, `uncertain`, plus tard
`answers`), avec ses deux fiches. Le corps actuel de `POST` (`qualifier` et `uncertain` à plat) s'aligne sur cet
objet.

#### Ce qui reste commun aux deux voies

1. **Un seul service** : `RelationLinkService`. Mêmes contrôles (§4), même erreur 400 avec la liste des liens en
   cause, quel que soit le point d'entrée.
2. **Les révisions des deux fiches montent.** Un lien écrit depuis A change aussi le champ miroir de B : sans ça, un
   client hors ligne garderait pour B une valeur périmée. **Renvoyé au lot « audit » (décidé le 03/12/2026)** : la
   révision, l'entrée d'audit côté fiche et la restauration se décident ensemble, pas en deux fois. En attendant,
   rien n'est incorrect : les contrôles de règles (verrou, unicité, boucles) se font dans la transaction, donc aucun
   lien n'est perdu ni dupliqué, et le front recharge la fiche après une écriture de relation. Ce qui manque est la
   détection de conflit : un client qui ne change que des liens et un autre qui ne change qu'un champ ne se voient pas
   conflictuels, et un client qui se fie à la révision pour recharger ne voit pas un lien changé par un autre. Cela
   compte surtout pour le mobile hors ligne : le lot « audit » doit précéder la synchronisation hors ligne des
   relations.
3. **Le même audit** (§8).
4. **Une seule identité** : le `link.id` lu sur une fiche est celui de `/relation-links/{id}`, et inversement.

#### Ce qui change pour les clients

| Changement | Impact |
|---|---|
| `SELECT_MULTIPLE_RECORDING_UNIT`, `_PHASE`, `_CONTAINER`, `_SPECIMEN`, `_STRATIGRAPHY` deviennent `RELATION` | l'affichage se choisit d'après `field.relation.targetTypes`, plus d'après `answerType` |
| le `qualifier` stratigraphique devient `link` | lecture des relations stratigraphiques à réécrire |
| un champ `SELECT_ONE_*` vers une fiche, s'il migre, devient une liste | lire `values[0]` |
| écriture | inchangée : ids nus, `add`, `remove` |

Une fois ce contrat en place, la migration des tables (§7) devient invisible pour les clients : seul le stockage
change.

## 4. Contrôles

Principes communs : vérification dans le service d'écriture (donc aussi pour l'import et l'API) ; un lien incertain
qui participe à une violation la transforme en avertissement ; le sélecteur de saisie ne propose que les cibles
compatibles ; une définition ne peut pas être modifiée d'une façon que ses liens existants violeraient (§4.4).

| Règle | Protection |
|---|---|
| doublon (relation simple) | index unique partiel + contrôle applicatif |
| choix unique, exclusion, boucle | contrôle applicatif sous verrou du projet |
| même institution, fiche existante, types acceptés, `cross_project` | résolution des deux extrémités par le service |

### 4.1 Interdire les boucles

Sur les liens d'une définition. Pour ajouter A → B, on vérifie qu'aucun chemin ne mène déjà de B à A :

```sql
-- Peut-on ajouter (:source_kind, :source_id) → (:target_kind, :target_id) dans la définition :def ?
WITH RECURSIVE atteint(kind, id) AS (
    SELECT :target_kind, :target_id
  UNION                              -- chaque fiche n'est visitée qu'une fois
    SELECT l.target_kind, l.target_id
    FROM atteint a
    JOIN relation_link l ON l.source_kind = a.kind AND l.source_id = a.id
    WHERE l.fk_relation_definition_id = :def
)
SELECT EXISTS (SELECT 1 FROM atteint WHERE kind = :source_kind AND id = :source_id);
```

- Exemple : A antérieur à B, B antérieur à C ; « C antérieur à A » est refusé, avec le chemin : « C est postérieur à
  B, et B est postérieur à A ; C ne peut donc pas être antérieur à A. »
- Bloquant si tous les liens de la boucle sont certains, avertissement sinon.
- Verrou applicatif `pg_advisory_xact_lock` sur le projet le temps de vérifier et d'écrire.
- Index (type, identifiant, définition) de chaque extrémité : le même sert au trigger de suppression (tous les liens
  d'une fiche) et aux lectures et au contrôle de boucle d'une définition.
- Les tables hiérarchiques actuelles gardent leur contrôle (`HierarchyCycleGuard`) tant qu'elles ne sont pas migrées.
- **Plus tard** : le synchrone comme équivalence (A synchrone de B, B < C, C < A n'est pas vu par le contrôle minimal).
  L'ajouter ne demandera ni migration ni changement de `relation_link`.

### 4.2 Exclusion

Une même paire ne peut pas être liée, dans un sens ou dans l'autre, par deux définitions déclarées exclusives (l'ordre
et la synchronie). Contrôle direct, par une requête sur la paire.

### 4.3 Types acceptés et choix unique

- Type et sous-type de chaque extrémité vérifiés à l'écriture, et revérifiés quand le sous-type d'une fiche change.
- Choix unique d'un côté : au plus un lien de ce côté pour une fiche. Le minimum relève du champ obligatoire.

### 4.4 Modifier ou supprimer une définition ou ses règles

- **Supprimer une définition qui a des liens est refusé.** Il faut d'abord supprimer ses liens, par une action explicite.
  Ses deux champs forment avec elle un tout : on ne supprime pas l'un des deux en laissant la définition incomplète.
- **L'identité d'une définition qui a des liens ne change pas** (simple ou complexe, symétrique, hiérarchique,
  qualificatif).
- **Restreindre une règle est refusé si des liens existants la violent**, parmi les liens des projets qui lisent ce jeu
  de règles (le projet ; ou les projets de l'institution sans règles propres ; ou tous les projets sans règles propres,
  pour le défaut de la plateforme) : retirer un type accepté encore utilisé,
  passer un côté en choix unique alors que des fiches ont plusieurs liens, cocher « interdire les boucles » sur des
  liens qui en contiennent, déclarer une exclusion entre deux définitions qui relient déjà la même paire. Le refus
  liste les liens en cause. Élargir une option (ajouter un type, passer en choix multiple) est toujours possible.

### 4.5 L'écran de configuration (tiroir de champ d'un projet)

Livré le 27/11/2026, dans le tiroir de champ de « Tables & champs » d'un projet (`relationDrawerSections.xhtml`,
`RelationFieldDrawerBean`, `RelationFieldSettingsService`) :

- **Créer un champ « Relation »** : fiches reliées de l'autre côté, simple ou complexe, symétrique, hiérarchique, libellé
  du champ miroir. Le champ, son miroir et la définition sont créés ensemble ; le miroir n'est placé sur aucune fiche,
  on le place ensuite depuis « Réutiliser un champ ». Le type d'un champ relation ne change plus.
- **Qualificatif** : une relation complexe est qualifiée par son propre champ (`CustomFieldRelation` est un champ de
  vocabulaire) ; la section « Valeurs possibles » configure ses qualificatifs.
- **Droits** : qui configure les champs du projet crée une relation et change son identité tant qu'elle n'a pas de lien ;
  l'identité d'une relation entre champs système (la stratigraphie) reste à l'administrateur de la plateforme.
- **Règles du projet** : boucles, choix unique de chaque côté, types acceptés, exclusions, paires miroir. Le tiroir d'un
  projet modifie les règles de ce projet seulement : la première modification lui en donne une copie, « Revenir aux règles
  héritées » la supprime. Enregistrer sans rien changer ne copie rien. Un refus affiche les liens en cause.
- **Sur la fiche** (React) : un champ `RELATION` s'édite avec `RelationFieldEditor`, qui lit `GET /relation-fields/{id}`
  (types acceptés, choix unique) et écrit par `/relation-links`, comme l'éditeur de stratigraphie qu'il généralise.

## 5. Comparer des champs différents

Le modèle ne cherche pas à rendre comparables deux façons de saisir la même chose. Dans les vues en liste, le champ
est une colonne ; un futur mécanisme de **fusion de colonnes** permettra de déclarer qu'un champ A correspond à la
valeur B de la colonne C. Les déductions (relations redondantes, héritage, séquences, dates) se feront hors de
SIAMOIS, à partir de l'export des relations.

## 6. Stratigraphie et reprise de l'existant

### 6.1 Configuration fournie par le module archéologie

Les deux définitions du §3.6 et leurs règles par défaut de la plateforme, sur les champs système actuels : `-328`
« Antérieur » (côté source, porté par l'UE postérieure) et `-329` « Postérieur » (son miroir) (définition ordre), `-330` Synchrone (définition synchronie). Le qualificatif de
l'ordre est stocké sur le lien ; plus tard, la durée de la relation (au plus court, au plus long) ira dans un
formulaire du lien. Sur l'UE, les bornes de datation sont de simples champs.

Les vocabulaires existants s'y prêtent déjà : la branche « relation vers une unité antérieure » (comble, coupe,
recouvre, s'appuie sur) et la branche « relation vers une unité postérieure » (est comblée par, est coupée par, est
recouverte par, est appuyée par) sont des **paires un à un** de concepts distincts. La branche synchrone n'a pas
besoin de correspondance.

**Les concepts sont désignés par leur `external_id`, jamais par leur identifiant de base**, qui varie d'une base à
l'autre (ou, à défaut, par leur appartenance aux branches des field codes `SIARU.STRATI.*`). Les identifiants des
champs système (`-328`, `-329`, `-330`) sont, eux, fixes par construction.

### 6.2 Reprise de `stratigraphic_relationship`

Aujourd'hui, une ligne stocke un seul concept, et `concept_direction` dit depuis quelle UE il se lit (vrai : depuis
`unit1`) ; la fiche d'en face n'affiche que le numéro.

**Étape 0, bloquante, avant d'écrire la migration** :

- auditer le trigger `order_strat_relationship` et `StratiTriggerInitializer` : ce qu'ils contrôlent ou modifient, pour
  que le nouveau mécanisme le reprenne ou que la perte soit actée (le code actuel indique qu'il ignore en silence
  l'insertion d'une paire inversée) ;
- inventorier les concepts **réellement utilisés** dans `stratigraphic_relationship` (distincts de ceux seulement
  présents dans les vocabulaires), avec leur sens (`concept_direction`), et la table de correspondance qui en découle :
  ancien concept → définition, sens, qualificatif ;
- fixer, par un test, quelle colonne de l'ancienne table est l'UE postérieure.

La reprise :

1. `asynchronous` vrai → lien de la définition ordre, faux → synchronie ; `uncertain` → colonne.
2. Chaque lien d'ordre est remis dans le sens de la relation : **source = l'UE postérieure**.
3. Le concept devient le qualificatif du lien (`fk_qualifier_concept_id`), **toujours pris dans la branche du qualificatif** : un
   concept de la branche miroir (« est recouverte par ») est remplacé par son correspondant (« recouvre »).
4. L'ancienne liste commune (`SIARU.STRATI`) reçoit des paires explicites (coupe / est coupée par, sur / sous,
   englobe / est englobée par, regroupe / est regroupée dans) ; ses termes sans inverse gardent le même concept.
5. Un **rapport de migration** liste les concepts utilisés sans correspondance connue (repris tels quels) et les termes
   qui ressemblent à de la hiérarchie (regroupe, englobe).
6. **L'ancienne table est supprimée, avec son historique** (changelog 2026-11-27-1, décidé le 27/11/2026) : plus
   aucun code ne la lit ni n'y écrit, le trigger `order_strat_relationship` et `StratiTriggerInitializer` sont retirés.
   SIAMOIS n'étant pas en production, l'historique de `stratigraphic_relationship_aud` n'est pas repris. Les liens
   non repris (« regroupe », « englobe ») ne sont utilisés par aucune base connue.
7. Comptages avant et après : lignes de l'ancienne table = liens ordre + synchronie ; liens incertains ; liens par
   qualificatif.

La reprise a été conçue sans base réelle (la base locale ne compte que 59 liens, dont un typé) : elle s'appuie sur les
correspondances connues et sur le rapport.

### 6.3 Phases et séquences : des sous-types d'UE (prévu)

L'UE est une entité générique, à laquelle les phases pouvaient déjà être rangées. Phases et séquences deviendront des
sous-types d'UE, reliés aux US et aux faits par une relation hiérarchique « regroupe » ; comme la définition ordre
n'accepte que US et Fait, elles n'entrent pas dans le contrôle de boucle. La migration de la table `phase` (prévue, non
faite) devra être précédée d'une revue du code qui suppose qu'une UE est une unité stratigraphique : listes et
compteurs, stratigraphie et graphe, export SDA, numérotation, vue en arbre. La mise en séquences n'est pas tranchée.

### 6.4 Livré sur le modèle actuel : graphe et liste des relations d'une UE

L'onglet « Graphe » de la fiche UE lit **un seul contrat** : `GET /api/v1/recording-units/{id}/relation-graph`, des
zones `parents`, `children`, `anterior`, `synchronous`, `posterior`, `others`, chacune un aperçu borné. Le back lit
chaque zone par `RelationFieldService` : **à la bascule, seul le branchement de `RelationField` change** (la zone
`others` se remplira des autres relations). L'écriture actuelle (`/stratigraphic-relationships`,
`RecordingUnitStratigraphyWriteService`) est **à remplacer** par `/relation-links` ; le front (`components/relationLinks`)
n'en dépend que par `api.ts`. La liste des relations (`GET /recording-units/{id}/relations`) lit elle aussi des
`RelationField`.

## 7. Ce que deviennent les autres tables actuelles

> **À trancher : la migration des champs système qui pointent vers une autre fiche.** Au-delà des trois champs
> stratigraphiques, de nombreux champs système sont en fait des relations, stockés en table ou en colonne. Leur
> migration vers le modèle de relations n'est pas décidée ; rien n'est prévu dans l'itération en cours.
>
> | Fiche | Champ système | Stockage actuel |
> |---|---|---|
> | UE, phase, étude, document, contenant, mobilier | Projet | colonne `fk_action_unit_id` |
> | Mobilier | UE d'origine | colonne `fk_recording_unit_id` |
> | UE | Fait partie de / Contient | `recording_unit_hierarchy` |
> | Mobilier | Fait partie de / Contient | `specimen_hierarchy` |
> | UE, mobilier | Phases | `recording_unit_phase`, `specimen_phase` |
> | Mobilier | Contenants | `specimen_container` |
> | Étude | UE, mobilier étudiés | `study_recording_unit`, `study_specimen` |
> | Document | UE, mobilier, lieux, phases, contenants | tables `*_document` |
> | Projet | Contexte spatial | `action_unit_spatial_context` |
> | UE | Lieu | colonne `fk_spatial_unit_id` |
> | Projet | Lieu principal | colonne |
> | Contenant | Lieu | colonne |
> | Document, mobilier | Lieu de stockage | colonne |
>
> Plusieurs champs sont déjà des miroirs sans le dire (les UE d'un projet ou d'une phase, le mobilier d'une UE ou d'un
> contenant). Questions à trancher : quels champs restent des **rattachements** en colonne (projet, UE d'origine du
> mobilier ?) et lesquels deviennent des relations ; les champs vers des **lieux** attendent la décision sur les lieux.
>
> **Ordre retenu (03/12/2026)** : le contrat d'API (§3.7) d'abord, puis l'écriture par le `PATCH` des relations
> configurables déjà en place, sans rien migrer. Ensuite, table par table, en commençant par
> `recording_unit_hierarchy` comme pilote : c'est déjà une paire de champs miroirs écrite par le `PATCH`. À reprendre
> pour ce pilote : `HierarchyCycleGuard` (remplacé par le contrôle de boucle de la définition hiérarchique), la vue en
> arbre, `NUM_PARENT`, `ID_PARENT` et le compteur `PARENT_RU` qui lisent le parent à la création,
> `RecordingUnitDTO.parents` côté JSF ; mesurer les requêtes récursives avant et après. Puis `specimen_hierarchy`, les
> relations système sans qualificatif (`recording_unit_phase`, `specimen_phase`, `specimen_container`, `study_*`),
> enfin les champs référence personnalisés (`custom_field_answer_*_answers`), chacun devenant une définition simple
> dont le miroir est créé sans être placé. Chaque migration garde les ids de champ ; SIAMOIS n'étant pas en
> production, on bascule directement comme pour la stratigraphie, l'ancienne table restant en lecture seule une
> livraison.

**Lot 9 (études et contexte spatial).** `study_recording_unit` et `study_specimen` deviennent deux définitions simples
hiérarchiques, l'étude étant le parent : « contient » -806 (UE, dont le champ -333 est « études ») et -807 (mobilier,
dont le champ -439 est « études »), règle de plateforme `no_cycle = false`, `cross_project = false`. `Study.recordingUnits`
et `Study.specimens` sont `@Transient` : `StudyService` écrit par `StudyLinks` (`setChildren`) après l'enregistrement et
hydrate le `StudyDTO` à chaque lecture. Le contexte spatial d'un projet (`action_unit_spatial_context`) devient la
définition -104 → -220 (projet → lieu), simple et non hiérarchique ; un lieu n'appartenant à aucun projet, le lien ne porte
que l'organisation. Il s'écrit **sans contrôle de permission** (`SpatialContextLinks`, `RelationTreeQueries.replaceChildrenUnchecked`) :
le contrôle de `RelationWriteAuthorizer` exigerait la permission « gérer les lieux » d'un éditeur de projet, qui
n'a jamais eu à la détenir. `ActionUnit.spatialContext` et `SpatialUnit.relatedActionUnitList` sont `@Transient` ; les
services remplissent le premier avant de mapper (`SpatialContextLinks.fill`, deux requêtes pour toute une page). La reprise
ne garde que les paires dont le projet et le lieu sont de la même organisation (l'étude, son UE ou son mobilier : même
projet, même organisation). La colonne `custom_field.answer_type` passe à 64 caractères : le discriminateur
`SELECT_MULTIPLE_SPATIAL_UNIT_TREE` (33) ne tenait pas dans les 31 d'origine. Sur la base locale : 39 liens de contexte repris, 0
écarté.

**Lot 10, étape 1 (UE d'origine du mobilier).** `specimen.fk_recording_unit_id` devient la définition -326 → -401
(« mobilier » de l'UE vers « unité d'enregistrement » du mobilier), simple et hiérarchique, l'UE étant le parent. Le lien
est **facultatif** : un mobilier peut ne pas avoir d'UE. `Specimen.recordingUnit` et `RecordingUnit.specimenList` sont
`@Transient` ; `SpecimenOriginLinks` écrit (`setupOrigin` dans `SpecimenService`) et remplit (`fill`, deux requêtes pour
une page). Le rattachement au projet reste `specimen.fk_action_unit_id`. La navigation « mobilier suivant/précédent »
d'une UE, les décomptes et le tri par nombre de mobiliers lisent `relation_link`.

**Lot 10, étape 2 (les lieux).** Le lieu principal d'un projet (champ -108), le lieu d'une UE (-304) et celui d'un contenant
(-603) deviennent trois définitions simples, non hiérarchiques, dont la source est la fiche et la cible le lieu ; le lieu
reçoit les champs inverses -221, -222 et -223. Un lieu n'appartenant à aucun projet, un lien porte le projet de sa source
(aucun pour un projet). La reprise ne garde que les paires de même organisation. Contrairement aux relations des lots
précédents, **les entités ne portent pas de champ `@Transient`** : `ActionUnit.mainLocation`,
`RecordingUnitParent.spatialUnit` et `Container.spatialUnit` sont des `@ManyToOne` en lecture seule dont la jointure est une
formule (`@JoinFormula`) sur `relation_link`, de sorte que les requêtes JPQL, les spécifications et les mappers existants
(`r.spatialUnit.id`, tri, filtre, DTO) fonctionnent sans changement. L'écriture passe par `PlaceLinks`
(`setMainLocation`, `setRecordingUnitPlace`, `setContainerPlace`), appelé par les services et les seeders après
l'enregistrement, sans contrôle de permission sur le lieu. `SpatialUnit.recordingUnitList` n'est plus mappé. Les
requêtes natives qui lisaient les colonnes (compteurs de lieu, stratigraphie du projet, mobilier d'un lieu) lisent
`relation_link`. La garde de suppression d'un lieu compte tous ses liens entrants (sauf la commune).

**Lot 10, étape 4 (lieu de conservation).** Le lieu où un mobilier (-435) ou un document (-729) est conservé, `fk_storage_place`,
devient une relation simple, non hiérarchique, du mobilier ou du document vers le lieu (champs inverses -224 et -225 sur
le lieu), comme les lieux de l'étape 2 (changelogs `2026-12-16-1` et `-2`, colonnes et colonnes d'audit supprimées). La
propriété `storagePlace` des deux entités est lue par une formule sur `relation_link` ; `SpecimenService` et
`DocumentService` l'écrivent par `PlaceLinks` après l'enregistrement. Le champ garde son type : rien ne change pour les clients.
Au passage, `EntityLinkGuard` ne compte plus comme bloquant, pour une UE, un mobilier ou un contenant, le lien vers son
propre lieu : il part avec la fiche ; c'est le lieu qui est bloqué tant qu'il est utilisé.

**Lot 10, étape 3 (réponses des champs référence).** Les réponses des champs personnalisés de type projet ou lieu
(`SELECT_ONE_ACTION_UNIT`, `SELECT_ONE_SPATIAL_UNIT`, `SELECT_MULTIPLE_SPATIAL_UNIT` et `_TREE`) sont des liens de
`relation_link` ; `custom_field_answer_action_unit_answers` et `custom_field_answer_spatial_unit_answers` disparaissent.
**Le champ garde son type** et rien ne change pour les clients (les suggestions externes INSEE et GeoPlateforme créent
leur lieu en amont, comme avant). Chaque champ est la **source de sa propre relation** simple, non hiérarchique, **sans
champ du côté cible** : `relation_definition.fk_target_field_id` devient facultatif (une relation peut ne définir qu'un
côté). Les liens partent de la fiche qui répond (UE, mobilier, phase, contenant, document, étude) vers le lieu ou le projet ;
leur ordre est l'ordre choisi. La fonction SQL `ensure_reference_field_definition` crée la définition et sa règle de
plateforme ; elle est appelée par le changelog pour les champs existants et à la première écriture pour un champ
créé plus tard (`ReferenceAnswerLinks`). La lecture et l'écriture passent par `CustomFieldAnswerService`
(`writeReferenceAnswer`, `referenceViewModels`) ; l'écriture ne vérifie pas les règles (le formulaire a déjà la
permission d'éditer la fiche). Les filtres et tris de l'API (`FieldQueryService.referenceTarget`) lisent les liens :
un choix unique se trie par libellé, un choix multiple par nombre de valeurs. Un changement de type de la fiche ne déplace plus
rien : les liens suivent la fiche, pas le jeu de réponses. Supprimer un champ supprime ses liens et sa définition.

Les tables ci-dessous **restent en place**, avec leur fonctionnement actuel. Si leur migration est décidée, elle se fera
**plus tard, au cas par cas**, le jour où une relation configurée doit les remplacer :

| Aujourd'hui | Plus tard |
|---|---|
| `recording_unit_hierarchy`, `specimen_hierarchy`, `action_hierarchy`, `spatial_hierarchy`, `container.parent`, `recording_unit_phase`, `specimen_phase`, `specimen_container`, `study_recording_unit` et `study_specimen` (migrées : UE, mobilier, lieux, projets, contenants, phases, mobilier dans les contenants, UE et mobilier des études) | relations hiérarchiques ; la vue en arbre et `HierarchyCycleGuard` suivent. Mesurer les requêtes récursives avant |
| `custom_field_answer_action_unit_answers`, `custom_field_answer_spatial_unit_answers` (migrées : lot 10, étape 3) | relations (choix unique ou multiple) ; une ligne par valeur, les valeurs d'une même fiche réparties sur plusieurs formulaires étant fusionnées |
| `action_unit.fk_main_location`, `recording_unit.fk_spatial_unit_id`, `container.fk_spatial_unit_id` (migrées : lot 10, étape 2) | relations simples |
| `action_unit_spatial_context` (migrée : lot 9, relation simple non hiérarchique, écrite sans contrôle de permission sur le lieu) | relation système |
| tables `*_document` | à trancher avec les documents |
| liens vers des personnes et des concepts | inchangés |
| `siamois_document.fk_action_unit_id`, `specimen.fk_action_unit_id` | restent des colonnes : ce sont des rattachements, pas des liens |

## 8. Conséquences pour l'audit (Envers)

- `relation_link` est audité : la stratigraphie a un historique à partir de la bascule. L'historique **antérieur**
  (`stratigraphic_relationship_aud`) est abandonné : SIAMOIS n'est pas en production.
- **Les liens supprimés avec leur fiche ne sont pas audités.** Le trigger de suppression agit en SQL, hors d'Envers ;
  c'était déjà le cas de l'ancienne table, que `ProjectDeletionService` vidait en SQL natif.
  Seuls les liens supprimés par l'utilisateur, à travers le service, laissent une révision. C'est un choix assumé.
- Les tables métier ne changent pas : aucune conséquence sur leur historique.
- Le qualificatif est une colonne du lien : il est historisé avec lui. Les autres attributs d'un lien complexe
  (plus tard) seront des réponses de champ, non auditées comme les autres réponses ; à traiter avec le chantier
  d'audit.
- Les règles (`relation_rule` et ses tables) sont de la configuration, auditées comme `form_config`.

## 9. Tables de relation hors données archéologiques

Pour mémoire — vocabulaires, droits et configuration, non concernés par ce modèle :

| Table | Relie |
|---|---|
| `concept_hierarchy` | concept parent → concept enfant (hiérarchique, reprise du thésaurus source) |
| `concept_related` | concept ↔ concepts associés |
| `collection_concept` | collection ↔ concepts |
| `profile_permission` | profil ↔ permissions |
| `person_profile_assignment` | personne ↔ profil, dans un périmètre (table porteuse de données) |
| `field_form_config` / `field_form_config_concept` | configuration de formulaire ↔ champs / concepts autorisés |

## 10. Points ouverts et plus tard

Ouverts :

- La migration des champs système qui pointent vers une autre fiche (§7) : lesquels restent des rattachements en
  colonne, lesquels deviennent des relations.
- Contrat d'API (§3.7) : le point d'entrée par lot de `/relation-links` pour les vues (reprendre ou remplacer
  `bulk/stratigraphy`) ; le sort des points d'entrée `parents` et `children` des UE (retirés, ou gardés une livraison
  comme simples relais).

- Les lieux : les liens vers un lieu et entre deux projets sont posés (§3.5). Reste, **dans un lot séparé
  (décidé le 03/12/2026)**, la configuration au niveau de l'institution : un champ relation sur la fiche lieu (le
  tiroir de champ ne sait aujourd'hui configurer que les fiches d'un projet), son écran de règles, et la vérification
  d'une règle d'institution contre ses liens sans projet. En attendant, les règles d'institution et de plateforme
  s'appliquent à ces liens mais ne se modifient pas depuis l'interface, et les liens vers un lieu se posent par
  `/relation-links` depuis un champ défini sur une autre fiche.
- Classement de `spatial_unit`, `container`, `siamois_document` : cœur ou module archéologie.
- Phase : niveau de mise en séquences ou période chronologique indépendante ; la mise en séquences elle-même.
- Documents : tables de liaison actuelles ou relation.

Plus tard (s'ajoutent sans migrer `relation_link`, sauf le pivot) :

- l'écran de configuration des relations (frontend) ;
- le formulaire du lien (autres attributs qu'un qualificatif : durée, commentaire), par portée ;
- le synchrone comme équivalence dans le contrôle de boucle ;
- des champs différents selon le type d'un même côté ;
- le lien complexe comme fiche à part entière (documents, étiquettes, liens vers un lien) ;
- la fusion de colonnes pour comparer des champs différents ;
- la table « autre » des types non archéologiques ; un pivot d'entités si un besoin transverse le justifie (migration
  mécanique de `relation_link`) ;
- la migration des tables hiérarchiques et de liaison (§7) ;
- les vues de relations (onglet « Lieux » d'un projet, graphe généralisé) ;
- l'export sémantique (CIDOC-CRM / CRMarchaeo) et le traitement externe des déductions.

## 11. Chantiers

1. ~~**Liens de documents**~~ **Fait (01–02/10/2026)** : table de liaison par type, projet obligatoire.
2. ~~**Table d'études unique**~~ **Fait (14/10/2026), backend et API.** Reste le front, les onglets « études » des
   fiches UE et mobilier, la liste d'organisation et la feuille `traitement` de l'export.
3. **Mouvements** : un seul mobilier par mouvement (actuel) ou plusieurs (`movement_specimen`).
4. **Relations** (§2 à §4), en étapes avec critère de sortie : socle de données (définitions, règles par portée, liens,
   trigger, index), écriture (contrôles, verrou, résolution des règles, cycle de vie des définitions et des règles),
   copie des règles par les modèles de projet, API, lecture. Le cœur SQL (trigger, requête de boucle, index
   partiel, écritures simultanées) est couvert par des **tests sur PostgreSQL (Testcontainers)** : les tests actuels
   n'ont pas de base de données.
5. **Bascule de la stratigraphie** (§6.1, §6.2) : étape 0 d'audit et d'inventaire, reprise, ancienne table gardée en
   lecture seule jusqu'à la livraison suivante.
6. **Contrat d'API des relations** (§3.7), avant de figer la v1 : type `RELATION` unique, objet `link`, écriture
   par le `PATCH` des fiches et par `/relation-links` (la révision des deux fiches est renvoyée au lot « audit ») ;
   mise à jour du client mobile en
   même temps.
7. **Autres migrations** (§7), au cas par cas, en commençant par `recording_unit_hierarchy`.
8. **Phases et séquences comme sous-types d'UE** (§6.3) : revue du code, puis migration de `phase`.
