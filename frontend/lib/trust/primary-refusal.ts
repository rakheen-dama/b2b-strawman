import type { ProblemDetail } from "@/lib/types";

/** Refusals whose title is shown with the sentence (X3); the API client keeps only the sentence. */
const TITLED_CODES: readonly unknown[] = ["PRIMARY_CHANGED", "PRIMARY_EXISTS"];

/** The title of a refused primary (678A), read structurally from a thrown `ApiError`. */
export function primaryRefusalTitle(error: unknown): { title?: string } {
  const problem = (error as { detail?: ProblemDetail } | null)?.detail;
  return problem?.title && TITLED_CODES.includes(problem.code) ? { title: problem.title } : {};
}
