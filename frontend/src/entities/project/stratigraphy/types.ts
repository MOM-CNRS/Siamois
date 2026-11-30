// GET /api/v1/projects/{id}/stratigraphy — ProjectStratigraphyResource.

export interface TypeRef {
  id: string;
  label: string;
}

// A unit joined by a stratigraphic link (`linked`), or only a unit that contains one, up the hierarchy.
export interface StratigraphyUnit {
  id: string;
  label: string | null;
  type: TypeRef | null;
  placeId: string | null;
  parentIds: string[];
  linked: boolean;
}

// A place of a linked unit, or a place above one.
export interface StratigraphyPlace {
  id: string;
  label: string | null;
  type: TypeRef | null;
  parentIds: string[];
}

// "stratigraphy" runs from the more recent unit (from) to the older (to); "synchronous" either way.
export interface StratigraphyLink {
  from: string;
  to: string;
  kind: "stratigraphy" | "synchronous";
  type: TypeRef | null;
  uncertain: boolean;
}

export interface ProjectStratigraphy {
  units: StratigraphyUnit[];
  places: StratigraphyPlace[];
  links: StratigraphyLink[];
}
