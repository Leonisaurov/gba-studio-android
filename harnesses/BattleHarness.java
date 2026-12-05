package studio.gba.harness;

import studio.gba.core.TurnBattleEngine;
import studio.gba.core.BattleTableAdapter;
import studio.gba.core.GameDataTable;
import studio.gba.core.GameEvent;
import studio.gba.core.GameProject;
import studio.gba.core.ProjectCodec;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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

        TurnBattleEngine.Combatant vanguard = new TurnBattleEngine.Combatant("Vanguardia", "", "Equipo A", 40, 12, 8, 7);
        TurnBattleEngine.Combatant medic = new TurnBattleEngine.Combatant("Médica", "", "Equipo A", 15, 5, 6, 4);
        TurnBattleEngine.Combatant raider = new TurnBattleEngine.Combatant("Asaltante", "", "Equipo B", 40, 10, 8, 8);
        TurnBattleEngine.BattleSession session = engine.createBattle(Arrays.asList(vanguard, medic, raider));
        Map<TurnBattleEngine.Combatant, TurnBattleEngine.Action> actions = new LinkedHashMap<>();
        actions.put(vanguard, TurnBattleEngine.Action.attack("Golpe pesado", "", 8));
        actions.put(medic, TurnBattleEngine.Action.heal("Botiquín", 3));
        actions.put(raider, TurnBattleEngine.Action.attack("Embate", "", 8));
        TurnBattleEngine.RoundResult round = session.playRound(actions);
        check(session.getRound() == 1 && round.winnerTeam == null, "Una ronda admite más de dos combatientes y continúa mientras quedan equipos vivos.");
        check(medic.getHp() > 0 && medic.getHp() < medic.getMaxHp(), "El objetivo enemigo se elige entre rivales vivos y la curación respeta el máximo.");
        check(round.log.contains("Botiquín") && round.log.contains("vitalidad"), "El turno registra la acción de curación.");
        Map<TurnBattleEngine.Combatant, TurnBattleEngine.Action> finishActions = new LinkedHashMap<>();
        finishActions.put(vanguard, TurnBattleEngine.Action.attack("Impacto", "", 100));
        finishActions.put(medic, TurnBattleEngine.Action.waitAction());
        finishActions.put(raider, TurnBattleEngine.Action.waitAction());
        TurnBattleEngine.RoundResult finish = session.playRound(finishActions);
        check(finish.winnerTeam != null && finish.winnerTeam.equals("Equipo A") && session.isFinished(), "La sesión anuncia la victoria al eliminar al último equipo rival.");

        TurnBattleEngine.Combatant guard = new TurnBattleEngine.Combatant("Guardia", "", "Rojo", 30, 5, 8, 10);
        TurnBattleEngine.Combatant attacker = new TurnBattleEngine.Combatant("Atacante", "", "Azul", 30, 10, 8, 1);
        TurnBattleEngine.BattleSession guardedDuel = engine.createBattle(Arrays.asList(guard, attacker));
        Map<TurnBattleEngine.Combatant, TurnBattleEngine.Action> guardActions = new LinkedHashMap<>();
        guardActions.put(guard, TurnBattleEngine.Action.defend("Cubrirse"));
        guardActions.put(attacker, TurnBattleEngine.Action.attack("Ataque", "", 8));
        guardedDuel.playRound(guardActions);
        check(guard.getHp() == 27, "Defender reduce a la mitad el siguiente golpe, aunque llegue después en el orden de velocidad.");
        check(TurnBattleEngine.Action.waitAction().getKind() == TurnBattleEngine.ActionKind.WAIT, "El sistema expone una acción neutral configurable.");

        GameDataTable arbitrary = new GameDataTable(null, "Autómatas", Arrays.asList(
                "Designación", "Facción", "Carga", "Fuerza", "Blindaje", "Agilidad"));
        GameDataTable.Record automaton = arbitrary.addRecord();
        automaton.put("Designación", "Reloj de sol"); automaton.put("Facción", "Aurora");
        automaton.put("Carga", "45"); automaton.put("Fuerza", "17"); automaton.put("Blindaje", "9"); automaton.put("Agilidad", "12");
        GameDataTable.Record sentinel = arbitrary.addRecord();
        sentinel.put("Designación", "Vigía"); sentinel.put("Facción", "Noche");
        sentinel.put("Carga", "36"); sentinel.put("Fuerza", "11"); sentinel.put("Blindaje", "14"); sentinel.put("Agilidad", "7");
        List<TurnBattleEngine.Combatant> mapped = BattleTableAdapter.createCombatants(arbitrary,
                "designación", "facción", "carga", "fuerza", "blindaje", "agilidad");
        check(mapped.size() == 2 && mapped.get(0).getName().equals("Reloj de sol")
                && mapped.get(0).getTeam().equals("Aurora") && mapped.get(0).getMaxHp() == 45
                && mapped.get(1).getDefense() == 14 && mapped.get(1).getSpeed() == 7,
                "El adaptador mapea nombres de columnas arbitrarios sin una plantilla fija.");
        List<TurnBattleEngine.Combatant> split = BattleTableAdapter.createCombatants(arbitrary,
                "Designación", "", "Carga", "Fuerza", "Blindaje", "Agilidad");
        check(split.get(0).getTeam().equals("Equipo A") && split.get(1).getTeam().equals("Equipo B"),
                "Sin columna de equipo, las filas se distribuyen en dos grupos reproducibles.");
        arbitrary.addField("Orden");
        automaton.put("Orden", "Curar"); sentinel.put("Orden", "Esperar");
        String romMapping = BattleTableAdapter.encodeRomProfileValue(arbitrary,
                "Designación", "Facción", "Carga", "Fuerza", "Blindaje", "Agilidad", "Orden");
        BattleTableAdapter.RomProfile profile = BattleTableAdapter.createRomProfile(arbitrary, romMapping);
        check(profile.getTeamCount() == 2
                        && profile.getCombatants().get(0).getDefaultAction() == TurnBattleEngine.ActionKind.HEAL
                        && profile.getCombatants().get(1).getDefaultAction() == TurnBattleEngine.ActionKind.WAIT,
                "El perfil ROM conserva acciones IA localizadas de filas genéricas.");
        GameProject linkedProject = GameProject.blank("Encuentro vinculado");
        linkedProject.getDataTables().add(arbitrary);
        GameEvent linkedBattle = new GameEvent(null, GameEvent.Trigger.INTERACT,
                GameEvent.Action.START_BATTLE, "target-id", romMapping, "", arbitrary.getId());
        linkedProject.getStartScene().getEvents().add(linkedBattle);
        GameProject reopened = new ProjectCodec().decode(new ProjectCodec().encode(linkedProject));
        GameEvent reopenedBattle = reopened.getStartScene().getEvents().get(0);
        BattleTableAdapter.RomProfile reopenedProfile = BattleTableAdapter.createRomProfile(reopened, reopenedBattle);
        check(reopenedBattle.getObjectId().equals(arbitrary.getId())
                        && reopenedBattle.getValue().equals(romMapping)
                        && reopenedProfile.getCombatants().get(1).getDefaultAction() == TurnBattleEngine.ActionKind.WAIT,
                "El vínculo de tabla, sus campos y las acciones sobreviven a guardar y reabrir el proyecto.");
        sentinel.put("Orden", "teletransportarse");
        boolean rejectedUnknownAction = false;
        try { BattleTableAdapter.createRomProfile(arbitrary, romMapping); }
        catch (IllegalArgumentException expected) { rejectedUnknownAction = expected.getMessage().contains("no se reconoce"); }
        check(rejectedUnknownAction, "El exportador informa cuando una acción de IA no pertenece al repertorio ejecutable.");
        System.out.println("BattleHarness: OK — equipos, acciones, victoria y mapeo de tablas arbitrarias.");
    }

    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
