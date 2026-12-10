package com.eden.migrator.adapter;

/** Una fuente de datos que se puede migrar entre dos cuentas. */
public interface DataAdapter {

    String id();

    String label();

    default boolean available() {
        return true;
    }

    Outcome run(MigrationContext ctx) throws Exception;

    record Outcome(boolean ok, boolean skipped, String detail) {
        public static Outcome ok(String detail) {
            return new Outcome(true, false, detail);
        }

        public static Outcome skip(String detail) {
            return new Outcome(true, true, detail);
        }

        public static Outcome fail(String detail) {
            return new Outcome(false, false, detail);
        }
    }
}
