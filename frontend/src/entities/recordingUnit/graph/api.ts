import {apiFetch} from "../../../api/client";
import type {GraphUnitRef, GraphZone, RelationGraph, RelationKind, RelationList} from "./types";

// GET /api/v1/recording-units/{id}/relation-graph — the unit's relations grouped by graph zone.
// `full` asks for up to 300 units per zone instead of 30, and the links between the units shown.
export async function getRelationGraph(id: string | number, full = false): Promise<RelationGraph> {
  const body = await apiFetch<RelationGraph | { data: RelationGraph }>(`/api/v1/recording-units/${id}/relation-graph${full ? "?full=true" : ""}`);
  return "data" in body ? body.data : body;
}

export interface RelationListParams {
  // The kinds to keep; none keeps them all.
  kinds: RelationKind[];
  search?: string;
  // "kind:asc", "kind:desc", "label:asc" or "label:desc".
  sort?: string;
  offset: number;
  limit: number;
}

// GET /api/v1/recording-units/{id}/relations — every relation of the unit, paged, each saying its kind.
export function getRelationList(id: string | number, params: RelationListParams): Promise<RelationList> {
  const query = new URLSearchParams({ offset: String(params.offset), limit: String(params.limit) });
  for (const kind of params.kinds) query.append("kind", kind);
  if (params.search) query.set("search", params.search);
  if (params.sort) query.set("sort", params.sort);
  return apiFetch<RelationList>(`/api/v1/recording-units/${id}/relations?${query.toString()}`);
}

// GET /api/v1/recording-units/{id}/children — the units a parent contains, at most `limit`, as graph units: the stratigraphy
// view shows, in the parent's box, those that have no relation with the unit.
export async function getParentUnits(parentId: string, limit = 60): Promise<GraphZone> {
  const body = await apiFetch<{ data?: Array<{ id?: string; fullIdentifier?: string }>; meta?: { total?: number } }>(
    `/api/v1/recording-units/${parentId}/children?offset=0&limit=${limit}`,
  );
  const values: GraphUnitRef[] = (body.data ?? []).flatMap((row) => (row.id ? [{ resourceId: row.id, resourceType: "recording-units", label: row.fullIdentifier ?? row.id }] : []));
  const total = body.meta?.total ?? values.length;
  return { values, total, complete: total <= values.length };
}
