package studio.gba.harness;

import studio.gba.core.TurnBattleEngine;

public final class BattleHarness {
    public static void main(String[] args) {
        TurnBattleEngine engine = new TurnBattleEngine();
        engine.setEffectiveness("Fuego", "Planta", 2.0);
        TurnBattleEngine.Combatant fast = new TurnBattleEngine.Combatant("Criatura A", "Fuego", 30, 14, 8, 12);
        TurnBattleEngine.Combatant slow = new TurnBattleEngine.Combatant("Criatura B", "Planta", 20, 10, 7, 4);
        TurnBattleEngine.Move fire = new TurnBattleEngine.Move("Chispa", "Fuego", 8);
        TurnBattleEngine.Move leaf = new TurnBattleEngine.Move("Hoja", "Planta", 8);

        TurnBattleEngine.TurnResult result = engine.playTurn(fast, fire, slow, leaf);
        check(result.log.contains("Chispa"), "El turno debe registrar el movimiento elegido.");
        check(slow.getHp() < slow.getMaxHp(), "El rival debe recibir daño.");
        check(result.log.indexOf("Criatura A usa Chispa") < result.log.indexOf("Criatura B usa Hoja"), "Quien tiene más velocidad debe atacar primero.");
        check(fast.getHp() < fast.getMaxHp(), "El rival debe responder cuando sigue en pie.");
        check(result.log.contains("daño"), "El registro debe describir el daño causado.");
        System.out.println("BattleHarness: OK — turnos, velocidad y efectividad personalizable.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
