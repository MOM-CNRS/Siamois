import {describe, expect, it, vi} from "vitest";
import {applyFilterAnswers} from "./applyFilterAnswers";

const answers = { "1": { value: "a" }, "2": { value: "b" }, "3": { value: "c" } };

describe("applyFilterAnswers", () => {
  it("writes everything in one request when the server accepts it", async () => {
    const patch = vi.fn().mockResolvedValue(undefined);
    expect(await applyFilterAnswers(patch, 7, answers)).toEqual([]);
    expect(patch).toHaveBeenCalledTimes(1);
    expect(patch).toHaveBeenCalledWith(7, answers);
  });

  it("keeps the answers that hold when the batch is refused, and names the refused ones", async () => {
    const patch = vi.fn(async (_id: string | number, body: Record<string, unknown>) => {
      if (Object.keys(body).length > 1 || "2" in body) throw new Error("400");
    });
    expect(await applyFilterAnswers(patch, 7, answers)).toEqual(["2"]);
    expect(patch).toHaveBeenCalledWith(7, { "1": { value: "a" } });
    expect(patch).toHaveBeenCalledWith(7, { "3": { value: "c" } });
  });

  it("does not retry a lone refused answer, and has nothing to do without answers", async () => {
    const patch = vi.fn().mockRejectedValue(new Error("400"));
    expect(await applyFilterAnswers(patch, 7, { "1": { value: "a" } })).toEqual(["1"]);
    expect(patch).toHaveBeenCalledTimes(1);
    expect(await applyFilterAnswers(patch, 7, {})).toEqual([]);
  });
});
