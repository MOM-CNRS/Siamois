import {apiFetch} from "../../../api/client";
import type {ProjectStratigraphy} from "./types";

// GET /api/v1/projects/{id}/stratigraphy — every stratigraphic link of the project, with the units, their containers
// and their places.
export async function getProjectStratigraphy(projectId: string | number): Promise<ProjectStratigraphy> {
  const body = await apiFetch<ProjectStratigraphy | { data: ProjectStratigraphy }>(`/api/v1/projects/${projectId}/stratigraphy`);
  return "data" in body ? body.data : body;
}
