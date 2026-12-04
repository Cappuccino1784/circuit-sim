package circuitsim.engine.analog;

/** Dense Gaussian elimination with partial pivoting. Good enough for a few hundred unknowns. */
final class LuSolver {
    /** Thrown when the matrix is singular; {@code column} is the unknown that could not be determined. */
    static final class SingularException extends Exception {
        final int column;

        SingularException(int column) {
            super(null, null, false, false);
            this.column = column;
        }
    }

    private LuSolver() {}

    /** Solves a·x = b. Both arrays are destroyed; the solution is returned in b. */
    static void solve(double[][] a, double[] b) throws SingularException {
        int n = b.length;
        double scale = 0;
        for (double[] row : a) for (double v : row) scale = Math.max(scale, Math.abs(v));
        double tiny = Math.max(scale, 1) * 1e-18;
        for (int col = 0; col < n; col++) {
            int pivot = col;
            double best = Math.abs(a[col][col]);
            for (int r = col + 1; r < n; r++) {
                double v = Math.abs(a[r][col]);
                if (v > best) { best = v; pivot = r; }
            }
            if (best <= tiny) throw new SingularException(col);
            if (pivot != col) {
                double[] tr = a[pivot]; a[pivot] = a[col]; a[col] = tr;
                double tb = b[pivot]; b[pivot] = b[col]; b[col] = tb;
            }
            double[] prow = a[col];
            double inv = 1.0 / prow[col];
            for (int r = col + 1; r < n; r++) {
                double[] row = a[r];
                double f = row[col] * inv;
                if (f == 0) continue;
                row[col] = 0;
                for (int c = col + 1; c < n; c++) row[c] -= f * prow[c];
                b[r] -= f * b[col];
            }
        }
        for (int r = n - 1; r >= 0; r--) {
            double s = b[r];
            double[] row = a[r];
            for (int c = r + 1; c < n; c++) s -= row[c] * b[c];
            b[r] = s / row[r];
        }
    }
}
