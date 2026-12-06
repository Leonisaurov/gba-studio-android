package studio.gba.harness;

import studio.gba.core.TurnBattleEngine;

/** Regression coverage for finite type chart multipliers. */
public final class BattleTypeChartValidationHarness {
    public static void main(String[] args) {
        TurnBattleEngine engine = new TurnBattleEngine();
        engine.setEffectiveness("Fuego", "Planta", 2.0);
        rejects(engine, Double.NaN, "NaN");
        rejects(engine, Double.POSITIVE_INFINITY, "infinito positivo");
        rejects(engine, Double.NEGATIVE_INFINITY, "infinito negativo");
        rejects(engine, -0.25, "multiplicador negativo");
        System.out.println("BattleTypeChartValidationHarness: OK — el gráfico de tipos rechaza multiplicadores inválidos.");
    }

    private static void rejects(TurnBattleEngine engine, double value, String description) {
        try {
            engine.setEffectiveness("Fuego", "Planta", value);
            throw new AssertionError("Debe rechazarse " + description + ".");
        } catch (IllegalArgumentException expected) { }
    }
}
