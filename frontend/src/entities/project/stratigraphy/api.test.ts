import {beforeEach, describe, expect, it, vi} from "vitest";
import {apiFetch} from "../../../api/client";
import {getProjectStratigraphy} from "./api";

vi.mock("../../../api/client", () => ({ apiFetch: vi.fn() }));

const mockedApiFetch = vi.mocked(apiFetch);
const body = { units: [], places: [], links: [] };

beforeEach(() => mockedApiFetch.mockReset());

describe("getProjectStratigraphy", () => {
  it("reads the project's stratigraphy, wrapped in data or not", async () => {
    mockedApiFetch.mockResolvedValueOnce({ data: body });
    await expect(getProjectStratigraphy(7)).resolves.toBe(body);
    expect(mockedApiFetch).toHaveBeenCalledWith("/api/v1/projects/7/stratigraphy");

    mockedApiFetch.mockResolvedValueOnce(body);
    await expect(getProjectStratigraphy("8")).resolves.toBe(body);
  });
});
