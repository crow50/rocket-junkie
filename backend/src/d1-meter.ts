// Counts the D1 rows a request or a tick reads and writes (issue #59). D1's limits are on rows read
// and written, and D1 reports both in the `meta` of every query, so this wraps the database the code
// already uses and adds them up. It records numbers only: never a query, a bound value or a row.

/** What one D1 query reports about itself. */
interface Meta {
  rows_read?: number;
  rows_written?: number;
}

export interface D1Usage {
  queries: number;
  rowsRead: number;
  rowsWritten: number;
}

export class D1Meter {
  #usage: D1Usage = { queries: 0, rowsRead: 0, rowsWritten: 0 };

  add(meta: Meta | undefined): void {
    this.#usage.queries++;
    this.#usage.rowsRead += meta?.rows_read ?? 0;
    this.#usage.rowsWritten += meta?.rows_written ?? 0;
  }

  snapshot(): D1Usage {
    return { ...this.#usage };
  }
}

class MeteredStatement {
  constructor(
    readonly inner: D1PreparedStatement,
    private readonly meter: D1Meter,
  ) {}

  bind(...values: unknown[]): MeteredStatement {
    return new MeteredStatement(this.inner.bind(...values), this.meter);
  }

  async run<T = Record<string, unknown>>(): Promise<D1Result<T>> {
    const result = await this.inner.run<T>();
    this.meter.add(result.meta);
    return result;
  }

  async all<T = Record<string, unknown>>(): Promise<D1Result<T>> {
    const result = await this.inner.all<T>();
    this.meter.add(result.meta);
    return result;
  }

  // `first` returns no meta of its own, so it asks for the rows and takes the first.
  async first<T = Record<string, unknown>>(column?: string): Promise<T | null> {
    const { results } = await this.all<Record<string, unknown>>();
    const row = results[0];
    if (row === undefined) return null;
    return (column === undefined ? row : row[column]) as T;
  }
}

/** The same database, with every query it answers added to `meter`. */
export function meterD1(db: D1Database, meter: D1Meter): D1Database {
  return {
    prepare: (sql: string) => new MeteredStatement(db.prepare(sql), meter),
    async batch(statements: MeteredStatement[]) {
      const results = await db.batch(statements.map((s) => s.inner));
      for (const r of results) meter.add(r.meta);
      return results;
    },
  } as unknown as D1Database;
}
