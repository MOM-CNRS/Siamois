# Création depuis une liste filtrée

Quand on crée une fiche depuis une liste qui a des filtres en place, la fiche reprend les valeurs que ces filtres
fixent : un filtre « Type = Tesson » donne une fiche de type Tesson, un filtre « Matériau = Céramique » donne une
fiche en céramique. Sans cela, la fiche créée sortirait du filtre et disparaîtrait de la liste, et l'utilisateur
croirait que la création a échoué.

Rédigé le 2026-12-02 sur `fix/various-fix`. Tout est côté front (`frontend/src`), aucun changement backend.

## 1. Ce que fait le mécanisme

1. **Le type** est pré-sélectionné dans le formulaire (modifiable), avec la mention « Type pré-rempli depuis le
   filtre de la liste ».
2. **Les autres champs** que les filtres fixent à une valeur unique sont écrits sur la fiche **juste après sa
   création**, qu'ils figurent ou non dans le formulaire de création.
3. **Le statut de validation** n'est jamais repris : une fiche créée est toujours « en cours » (`INCOMPLETE`).
4. Un toast prévient quand la fiche créée **n'apparaîtra pas dans la liste** (autre type que le filtre, ou filtre
   de statut qui exclut « en cours »).

Sont pris en compte les filtres de l'utilisateur et les filtres fixes d'un onglet configuré (ceux de l'onglet
l'emportent sur la même clé).

## 2. Quels filtres sont repris

Seuls ceux qui désignent **une seule valeur** (`panels/list/filterAnswers.ts`) :

| Filtre | Repris ? |
|---|---|
| `in` avec une seule valeur (option, concept, référence) | oui |
| texte avec l'opérateur « est » | oui |
| plage en égalité (`from === to`, opérateur `eq`) sur un nombre ou une date | oui |
| `in` avec plusieurs valeurs, `notIn` | non : rien ne dit laquelle prendre |
| `contains`, `startsWith`, bornes `gte` / `lte` / `between` | non |
| `empty` / `notEmpty` | non |

Une valeur reprise sur un champ à choix multiple devient une liste d'un seul élément (`values: [v]`).

Ne sont jamais repris :

- **le statut de validation** (clé `-901`, binding `validationStatus`) ;
- **le champ type** (binding `type`) : il passe par `prefill.typeId`, pas par une réponse ;
- **un champ absent du formulaire du type** de la nouvelle fiche : un filtre sur une colonne que ce type n'a pas ne
  dit rien de la fiche ;
- **un champ que le formulaire de création demande déjà** : la saisie de l'utilisateur prime.

## 3. Le trajet des données

```
EntityListPanel                       CreatePrefill (entities/shared/types.ts)
  state.filters + fixedFilters  ───►  typeId, typeLabel, typeFromFilter,
  catalogue de champs                 filters, filterFields
                                              │
                                              ▼
                                formulaire de création (par entité)
                                  ├─ type pré-sélectionné + mention
                                  ├─ création de la fiche (sans les valeurs des filtres)
                                  └─ useFilterCreation : écriture des valeurs, toasts
```

- [EntityListPanel.tsx](../frontend/src/panels/EntityListPanel.tsx) construit le prefill (`prefillFromFilters`,
  mémoïsé). Le type vient de `fixedTypeChoiceOf` ([fixedType.ts](../frontend/src/panels/list/fixedType.ts)) : un
  filtre `in` à une valeur sur le champ type, avec le libellé que le filtre a gardé.
- `prefill.filters` porte tous les filtres ; `prefill.filterFields` porte le catalogue de champs de la liste (pour
  les formulaires qui n'ont pas de formulaire par type, voir §5).
- Le prefill arrive au formulaire par `config.list.createForm`, comme les autres informations de contexte
  (`parent`, `phase`…).

## 4. Écriture des valeurs : après la création, jamais avec

Les valeurs des filtres sont écrites par un **PATCH des réponses après la création**, pas dans la requête de
création. Raisons :

- seules l'UE et le mobilier acceptent `answers` à la création côté backend ; phase, contenant, étude, document,
  lieu et projet non ;
- le serveur refuse une requête entière pour une seule valeur que les règles du formulaire interdisent. Mettre les
  valeurs dans la création ferait échouer la création elle-même : l'utilisateur ne pourrait plus créer depuis cette
  liste sans retirer son filtre.

[applyFilterAnswers.ts](../frontend/src/components/create/applyFilterAnswers.ts) : le lot est envoyé en une requête ;
s'il est refusé, chaque réponse est retentée seule. Celles qui passent sont gardées, les autres sont renvoyées pour
être nommées dans un toast. **Rien ne peut annuler la création.**

L'écriture n'est donc pas atomique : la fiche existe pendant un court instant sans ces valeurs.

## 5. Règles conditionnelles

Une valeur de filtre peut être incohérente avec les règles du formulaire (champ désactivé par une condition,
contrainte d'ordre entre deux dates). Deux protections :

1. **Avant l'envoi** — [filterAnswerRules.ts](../frontend/src/panels/list/filterAnswerRules.ts) évalue les règles
   de la mise en page du type (`layoutJson`, évaluateur de `frontend/src/rules/`) sur toutes les valeurs de départ
   (type, champs du formulaire, valeurs des filtres) et écarte celles qui seraient refusées : champ désactivé,
   contrainte violée. Les valeurs sont écartées **une par une**, règles réévaluées à chaque fois : retirer une
   valeur peut en désactiver une autre, et de deux valeurs qui se contredisent une seule est retirée. Les règles
   « options » (concept hors liste liée) ne sont pas évaluées ici, les listes d'options n'étant connues que du
   serveur.
2. **Après l'envoi** — le repli du §4 rattrape tout ce que le serveur refuse quand même.

Dans les deux cas, les valeurs écartées sont nommées dans le toast : « Fiche créée. Valeurs des filtres non
appliquées (refusées par les règles du formulaire) : … ».

## 6. Par entité

| Entité | Formulaire | Type du filtre | Valeurs écrites par |
|---|---|---|---|
| UE, phase, contenant, étude, document | `TypeOnlyCreateForm` | pré-sélectionné parmi les types déclarés du projet | `patchAnswers` de l'entité, règles évaluées sur le formulaire du type |
| Mobilier | `entities/find/CreateForm.tsx` | idem, avant le « dernier type utilisé » | `patchFindAnswers`, règles évaluées sur `find-types` |
| Lieu | `entities/place/CreateForm.tsx` | pré-sélectionné, libellé du filtre | `patchPlaceAnswers` ; les champs que ce PATCH ne sait pas écrire (adresse) sont ignorés |
| Projet | `entities/project/CreateForm.tsx` | pré-sélectionné une fois le champ type chargé | `patchProject(id, { answers })` |

Lieu et projet n'ont **ni formulaire par type ni règles** (ils restent codés en dur) : leurs valeurs sont lues contre
le catalogue de champs de la liste (`prefill.filterFields`), sans évaluation préalable ; seul le repli du §4 les
protège. Les champs que ces formulaires demandent eux-mêmes (nom, identifiant, type, lieu principal, contexte
spatial) ne sont pas repris des filtres.

## 7. Le statut de validation

Une fiche est toujours créée « en cours ». Le statut est une colonne propre à la liste (clé `-901`), pas un champ de
formulaire : `filterAnswers` l'ignore explicitement (par clé et par binding), pour qu'un changement futur du
catalogue ne puisse pas l'appliquer par erreur. Si le filtre de statut exclut « en cours » (par exemple « Validé »),
`statusFilterHidesNewEntity` déclenche le toast « fiche masquée par les filtres ».

## 8. Où est le code

| Rôle | Fichier |
|---|---|
| Filtres → réponses ; statut jamais repris ; détection du statut qui masque | `panels/list/filterAnswers.ts` |
| Règles : écarter les valeurs que le formulaire refuserait | `panels/list/filterAnswerRules.ts` |
| Type unique d'un filtre (id + libellé) | `panels/list/fixedType.ts` |
| Écriture après création avec repli champ par champ | `components/create/applyFilterAnswers.ts` |
| Écriture, toasts « valeurs refusées » et « fiche masquée » | `components/create/useFilterCreation.ts` |
| Valeurs des filtres dans les formulaires par type | `components/create/useCreateFields.tsx` |
| Type pré-sélectionné, mention | `components/create/TypeOnlyCreateForm.tsx` et les formulaires mobilier, lieu, projet |
| Contrat | `CreatePrefill` dans `entities/shared/types.ts` |

## 9. Limites connues et pistes

- **Pas atomique** : création puis PATCH. Étendre `answers` aux requêtes de création des autres entités côté
  backend permettrait de tout envoyer d'un coup, mais le refus d'une valeur ferait alors échouer la création, ce
  que le repli actuel évite ; il faudrait un mode « valeurs facultatives » côté serveur.
- **Règles « options »** non évaluées côté client (lieu, projet : aucune règle évaluée).
- **Seul un filtre à valeur unique est repris** ; les filtres multi-valeurs, plages et négations ne donnent rien.
- **Relations** (lieu parent, UE parent en vue arbre) : non gérées ; le parent du contexte (`prefill.parent`) reste
  prioritaire et n'est jamais déduit d'un filtre.
- **Tests** : les briques (`filterAnswers`, `filterAnswerRules`, `applyFilterAnswers`, `fixedType`) ont des tests
  unitaires ; il manque un test de bout en bout d'un formulaire (type pré-rempli, PATCH, toasts).
