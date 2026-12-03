import {apiFetch} from "../../api/client";
import {fetchList} from "../shared/listApi";
import type {AnswerInputBody} from "../../fields/types";
import type {ListParams, PagedResult} from "../shared/types";
import type {PlaceDetail, PlaceSummary} from "./types";

interface PlaceResponseBody {
  data: PlaceDetail;
}

// GET /api/v1/places?organizationId=… (organization-wide list, OrganizationListsControllerApi),
// through the shared fetchList like every other entity's list.
export async function listPlaces(params: ListParams): Promise<PagedResult<PlaceSummary>> {
  return fetchList<PlaceSummary>("places", params);
}

export async function getPlace(id: string | number): Promise<PlaceDetail> {
  const body = await apiFetch<PlaceResponseBody>(`/api/v1/places/${id}`);
  return body.data;
}

// PlacePatchRequest has no generic `answers` map (unlike Phase/Container) — it's the flat
// name/typeConceptId/address/placeNumber/geom shape PlaceControllerApi.patch already exposed
// before this fiche existed. This adapter translates the field-id-keyed answers FieldEditCell/
// CellEditOverlay produce (same call shape every other fiche's patchAnswers uses) into that flat
// request, so PlaceFicheTab.tsx can reuse the same generic editing path as Phase/Container/etc.
// without PlacePatchRequest itself changing. Deliberately does not support the address field —
// see types.ts's own note on why `answers` never carries one to translate in the first place.
export async function patchPlaceAnswers(
  id: string | number,
  answers: Record<string, AnswerInputBody>,
): Promise<PlaceDetail> {
  const response = await apiFetch<PlaceResponseBody>(`/api/v1/places/${id}`, {
    method: "PATCH",
    body: placePatchBody(answers),
  });
  return response.data;
}

/**
 * The flat PlacePatchRequest the field-id-keyed answers stand for: what a place's PATCH, unit or
 * bulk, sends.
 */
export function placePatchBody(answers: Record<string, AnswerInputBody>): Record<string, unknown> {
  const body: Record<string, unknown> = {};
  for (const [fieldId, input] of Object.entries(answers)) {
    const value = input.value;
    switch (fieldId) {
      case String(NAME_FIELD_ID):
        body.name = value;
        break;
      case String(TYPE_FIELD_ID):
        body.typeConceptId = value == null ? null : Number(value);
        break;
      case String(PLACE_NUMBER_FIELD_ID):
        body.placeNumber = value;
        break;
      case String(INSEE_CODE_FIELD_ID):
        body.inseeCode = value;
        break;
      case String(LOCALITY_NAME_FIELD_ID):
        body.localityName = value;
        break;
      case String(ADDRESS_STREET_FIELD_ID):
        body.addressStreet = value;
        break;
      case String(ADDRESS_POSTCODE_FIELD_ID):
        body.addressPostcode = value;
        break;
      case String(ADDRESS_CITY_FIELD_ID):
        body.addressCity = value;
        break;
      // The commune of a parcel or an address: the id of a commune place (null removes it).
      case String(COMMUNE_FIELD_ID):
        body.communeId = value == null || value === "" ? null : Number(value);
        break;
      case String(PARCEL_SECTION_FIELD_ID):
        body.parcelSection = value;
        break;
      case String(PARCEL_NUMBER_FIELD_ID):
        body.parcelNumber = value;
        break;
      case String(COMMENTS_FIELD_ID):
        body.comments = value;
        break;
      case String(SHOM_MAP_NUMBER_FIELD_ID):
        body.shomMapNumber = value;
        break;
      // Edited as WKT/EWKT text: PlacePatchRequest.geomWkt, which the server parses (geom is GeoJSON).
      case String(GEOM_FIELD_ID):
        body.geomWkt = value;
        break;
      // The address object has no editor, so it should not reach this: fail loudly rather than
      // report a save that silently wrote nothing.
      default:
        throw new Error(`Champ ${fieldId} non modifiable sur un lieu`);
    }
  }
  return body;
}

/** Whether a place's PATCH can write this field (the address, for one, has no editor and is refused). */
export function isPlaceFieldPatchable(fieldId: string): boolean {
  try {
    placePatchBody({ [fieldId]: { value: null } });
    return true;
  } catch {
    return false;
  }
}

// SpatialUnit's own field ids (SpatialUnit.NAME_FIELD/.SPATIAL_UNIT_TYPE_FIELD/.PLACE_NUMBER_FIELD
// in Java) — negative, stable, hand-assigned system-field ids, mirrored here the same way
// entities/find/findTypes.ts and others key off a fixed field id rather than re-deriving it from
// valueBinding (category/type namespaces collide across entities, id doesn't).
const NAME_FIELD_ID = -202;
const TYPE_FIELD_ID = -201;
const PLACE_NUMBER_FIELD_ID = -205;
const INSEE_CODE_FIELD_ID = -206;
const LOCALITY_NAME_FIELD_ID = -207;
const COMMENTS_FIELD_ID = -208;
const SHOM_MAP_NUMBER_FIELD_ID = -209;
const ADDRESS_STREET_FIELD_ID = -211;
const ADDRESS_POSTCODE_FIELD_ID = -212;
const ADDRESS_CITY_FIELD_ID = -213;
const COMMUNE_FIELD_ID = -218;
const PARCEL_SECTION_FIELD_ID = -214;
const PARCEL_NUMBER_FIELD_ID = -215;
const GEOM_FIELD_ID = -210;

// Mirrors PlaceCreateRequest's required trio — address/placeNumber/geom stay editable afterward
// on the fiche, same reduction as the other create overlays.
export interface PlaceCreateBody {
  organizationId: number;
  name: string;
  typeConceptId: string;
  // The new place becomes a direct child of parentPlaceId / the direct parent of childPlaceId.
  parentPlaceId?: string | number;
  childPlaceId?: string | number;
}

interface PlaceCreatedResponseBody {
  data: { id: string; name: string; code?: string | null };
}

export async function createPlace(body: PlaceCreateBody): Promise<{ id: string }> {
  const response = await apiFetch<PlaceCreatedResponseBody>("/api/v1/places", {
    method: "POST",
    body: {
      organizationId: body.organizationId,
      name: body.name,
      typeConceptId: Number(body.typeConceptId),
      parentPlaceId: body.parentPlaceId != null ? Number(body.parentPlaceId) : undefined,
      childPlaceId: body.childPlaceId != null ? Number(body.childPlaceId) : undefined,
    },
  });
  return response.data;
}

// POST /api/v1/places/{id}/duplicate — same fields and parents, named "name (n)".
export async function duplicatePlace(id: string | number): Promise<{ id: string }> {
  const response = await apiFetch<PlaceCreatedResponseBody>(`/api/v1/places/${id}/duplicate`, { method: "POST" });
  return response.data;
}

/**
 * The header's save: a new name (a place's identifier is its name) and/or a new type, in one
 * PATCH — the flat `name` / `typeConceptId` of PlacePatchRequest.
 */
export async function patchPlaceHeader(
  id: string | number,
  changes: { name?: string; typeId?: string | null },
): Promise<PlaceDetail> {
  const body: Record<string, unknown> = {};
  if (changes.name !== undefined) body.name = changes.name;
  if (changes.typeId !== undefined) body.typeConceptId = changes.typeId == null ? null : Number(changes.typeId);
  const response = await apiFetch<PlaceResponseBody>(`/api/v1/places/${id}`, { method: "PATCH", body });
  return response.data;
}
