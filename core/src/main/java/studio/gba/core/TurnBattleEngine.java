package studio.gba.core;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Resolución determinista de turnos, grupos, atributos y acciones. */
public final class TurnBattleEngine {
    public enum ActionKind { ATTACK, HEAL, DEFEND, WAIT }

    /** Acción reutilizable. Los objetivos se eligen por regla: enemigo con menos vitalidad o aliado más herido. */
    public static final class Action {
        private final String name;
        private final ActionKind kind;
        private final String type;
        private final int power;

        public Action(String name, ActionKind kind, String type, int power) {
            this.name = name == null || name.trim().isEmpty() ? defaultActionName(kind) : name.trim();
            this.kind = kind == null ? ActionKind.ATTACK : kind;
            this.type = type == null ? "" : type;
            this.power = Math.max(0, power);
        }
        public static Action attack(String name, String type, int power) { return new Action(name, ActionKind.ATTACK, type, power); }
        public static Action heal(String name, int amount) { return new Action(name, ActionKind.HEAL, "", amount); }
        public static Action defend(String name) { return new Action(name, ActionKind.DEFEND, "", 0); }
        public static Action waitAction() { return new Action("Esperar", ActionKind.WAIT, "", 0); }
        public String getName() { return name; }
        public ActionKind getKind() { return kind; }
        public String getType() { return type; }
        public int getPower() { return power; }
    }

    public static final class Combatant {
        private final String name;
        private final String type;
        private final String team;
        private final int maxHp;
        private final int attack;
        private final int defense;
        private final int speed;
        private final ActionKind defaultAction;
        private int hp;
        private boolean guarding;

        public Combatant(String name, String type, int hp, int attack, int defense, int speed) {
            this(name, type, "Equipo", hp, attack, defense, speed);
        }

        public Combatant(String name, String type, String team, int hp, int attack, int defense, int speed) {
            this(name, type, team, hp, attack, defense, speed, ActionKind.ATTACK);
        }

        public Combatant(String name, String type, String team, int hp, int attack, int defense, int speed,
                         ActionKind defaultAction) {
            this.name = name == null || name.isEmpty() ? "Luchador" : name;
            this.type = type == null ? "" : type;
            this.team = team == null || team.trim().isEmpty() ? "Equipo" : team.trim();
            this.maxHp = Math.max(1, hp);
            this.hp = this.maxHp;
            this.attack = Math.max(1, attack);
            this.defense = Math.max(1, defense);
            this.speed = Math.max(0, speed);
            this.defaultAction = defaultAction == null ? ActionKind.ATTACK : defaultAction;
        }
        public String getName() { return name; }
        public String getType() { return type; }
        public String getTeam() { return team; }
        public int getMaxHp() { return maxHp; }
        public int getHp() { return hp; }
        public int getAttack() { return attack; }
        public int getDefense() { return defense; }
        public int getSpeed() { return speed; }
        public ActionKind getDefaultAction() { return defaultAction; }
        public boolean isFainted() { return hp <= 0; }
        private void damage(int amount) { hp = Math.max(0, hp - amount); }
        private int heal(int amount) {
            int before = hp;
            hp = (int) Math.min(maxHp, (long) hp + Math.max(0, amount));
            return hp - before;
        }
    }

    public static final class Move {
        private final String name;
        private final String type;
        private final int power;
        public Move(String name, String type, int power) {
            this.name = name == null || name.isEmpty() ? "Golpe" : name;
            this.type = type == null ? "" : type;
            this.power = Math.max(1, power);
        }
        public String getName() { return name; }
        public String getType() { return type; }
        public int getPower() { return power; }
    }

    public static final class TurnResult {
        public final String log;
        public final String winner;
        TurnResult(String log, String winner) { this.log = log; this.winner = winner; }
    }

    public static final class RoundResult {
        public final String log;
        public final String winnerTeam;
        public final int round;
        RoundResult(String log, String winnerTeam, int round) { this.log = log; this.winnerTeam = winnerTeam; this.round = round; }
    }

    /** Combate genérico por equipos. Puede tener cualquier número de combatientes y acciones por turno. */
    public final class BattleSession {
        private final List<Combatant> combatants;
        private int round;
        private String winnerTeam;

        public BattleSession(List<Combatant> combatants) {
            if (combatants == null || combatants.size() < 2) throw new IllegalArgumentException("Se necesitan al menos dos combatientes.");
            this.combatants = new ArrayList<>(combatants);
            Set<String> teams = new LinkedHashSet<>();
            for (Combatant combatant : this.combatants) {
                if (combatant == null) throw new IllegalArgumentException("La lista no puede contener combatientes vacíos.");
                teams.add(combatant.team.toLowerCase(Locale.ROOT));
            }
            if (teams.size() < 2) throw new IllegalArgumentException("El combate necesita al menos dos equipos.");
        }

        public List<Combatant> getCombatants() { return Collections.unmodifiableList(combatants); }
        public int getRound() { return round; }
        public String getWinnerTeam() { return winnerTeam; }
        public boolean isFinished() { return winnerTeam != null; }

        /** Ejecuta las acciones de quienes siguen en pie, en orden de velocidad. */
        public RoundResult playRound(Map<Combatant, Action> selectedActions) {
            if (isFinished()) return new RoundResult("El combate terminó.", winnerTeam, round);
            ++round;
            List<Combatant> order = new ArrayList<>(combatants);
            order.sort(Comparator.comparingInt(Combatant::getSpeed).reversed());
            StringBuilder log = new StringBuilder();
            for (Combatant actor : order) {
                if (actor.isFainted()) continue;
                Action action = selectedActions == null ? null : selectedActions.get(actor);
                if (action == null) action = defaultActionFor(actor);
                resolve(actor, action, log);
                winnerTeam = determineWinnerTeam();
                if (winnerTeam != null) break;
            }
            if (winnerTeam == null && log.length() == 0) log.append("No hay acciones disponibles.");
            return new RoundResult(log.toString(), winnerTeam, round);
        }

        private void resolve(Combatant actor, Action action, StringBuilder log) {
            if (action.kind == ActionKind.ATTACK) {
                Combatant target = weakestLiving(opponentsOf(actor));
                if (target == null) return;
                double factor = typeChart.getOrDefault(key(action.type, target.type),
                        !action.type.isEmpty() && action.type.equalsIgnoreCase(target.type) ? 1.5 : 1.0);
                int damage = Math.max(1, (int) Math.floor((Math.max(1, action.power) * (double) actor.attack
                        / target.defense) * 0.5 * factor));
                if (target.guarding) { damage = Math.max(1, (damage + 1) / 2); target.guarding = false; }
                target.damage(damage);
                appendLog(log, actor.name + " usa " + action.name + " contra " + target.name + " y causa " + damage + " de daño.");
            } else if (action.kind == ActionKind.HEAL) {
                Combatant target = mostInjured(livingTeam(actor));
                if (target == null || target.hp == target.maxHp) {
                    appendLog(log, actor.name + " intenta " + action.name + ", pero su equipo no necesita curación.");
                    return;
                }
                int recovered = target.heal(Math.max(1, action.power));
                appendLog(log, actor.name + " usa " + action.name + " en " + target.name + " y recupera " + recovered + " de vitalidad.");
            } else if (action.kind == ActionKind.DEFEND) {
                actor.guarding = true;
                appendLog(log, actor.name + " usa " + action.name + " y reduce el próximo golpe a la mitad.");
            } else {
                appendLog(log, actor.name + " espera.");
            }
        }

        private List<Combatant> opponentsOf(Combatant actor) {
            List<Combatant> result = new ArrayList<>();
            for (Combatant candidate : combatants) if (!candidate.isFainted() && !sameTeam(actor, candidate)) result.add(candidate);
            return result;
        }

        private List<Combatant> livingTeam(Combatant actor) {
            List<Combatant> result = new ArrayList<>();
            for (Combatant candidate : combatants) if (!candidate.isFainted() && sameTeam(actor, candidate)) result.add(candidate);
            return result;
        }

        private Combatant weakestLiving(List<Combatant> candidates) {
            Combatant weakest = null;
            for (Combatant candidate : candidates) if (weakest == null || candidate.hp < weakest.hp) weakest = candidate;
            return weakest;
        }

        private Combatant mostInjured(List<Combatant> candidates) {
            Combatant injured = null;
            for (Combatant candidate : candidates) {
                if (candidate.hp < candidate.maxHp && (injured == null
                        || (candidate.maxHp - candidate.hp) > (injured.maxHp - injured.hp))) injured = candidate;
            }
            return injured;
        }

        private String determineWinnerTeam() {
            String surviving = null;
            for (Combatant candidate : combatants) {
                if (candidate.isFainted()) continue;
                if (surviving == null) surviving = candidate.team;
                else if (!surviving.equalsIgnoreCase(candidate.team)) return null;
            }
            return surviving;
        }
    }

    private final Map<String, Double> typeChart = new HashMap<>();

    public BattleSession createBattle(List<Combatant> combatants) { return new BattleSession(combatants); }

    public void setEffectiveness(String attackType, String defenderType, double multiplier) {
        if (attackType == null || defenderType == null || Double.isNaN(multiplier)
                || Double.isInfinite(multiplier) || multiplier < 0) {
            throw new IllegalArgumentException("Tipo y multiplicador deben ser válidos.");
        }
        typeChart.put(key(attackType, defenderType), multiplier);
    }

    public TurnResult playTurn(Combatant first, Move firstMove, Combatant second, Move secondMove) {
        if (first == null || second == null || firstMove == null || secondMove == null) throw new IllegalArgumentException("Faltan combatientes o movimientos.");
        if (first.isFainted() || second.isFainted()) return new TurnResult("El combate terminó.", winner(first, second));
        StringBuilder log = new StringBuilder();
        Combatant faster = first.getSpeed() >= second.getSpeed() ? first : second;
        Combatant slower = faster == first ? second : first;
        Move fasterMove = faster == first ? firstMove : secondMove;
        Move slowerMove = faster == first ? secondMove : firstMove;
        strike(faster, slower, fasterMove, log);
        if (!slower.isFainted()) strike(slower, faster, slowerMove, log);
        return new TurnResult(log.toString(), winner(first, second));
    }

    private void strike(Combatant attacker, Combatant defender, Move move, StringBuilder log) {
        double factor = typeChart.getOrDefault(key(move.getType(), defender.getType()),
                move.getType().equalsIgnoreCase(defender.getType()) && !move.getType().isEmpty() ? 1.5 : 1.0);
        int damage = Math.max(1, (int) Math.floor((move.getPower() * (double) attacker.getAttack() / defender.getDefense()) * 0.5 * factor));
        defender.damage(damage);
        if (log.length() > 0) log.append('\n');
        log.append(attacker.getName()).append(" usa ").append(move.getName()).append(" y causa ").append(damage).append(" de daño.");
    }

    private String winner(Combatant first, Combatant second) {
        if (first.isFainted() && second.isFainted()) return "Empate";
        if (first.isFainted()) return second.getName();
        if (second.isFainted()) return first.getName();
        return null;
    }

    private String key(String attackType, String defenseType) {
        return attackType.toLowerCase(Locale.ROOT) + "|" + defenseType.toLowerCase(Locale.ROOT);
    }

    private static boolean sameTeam(Combatant first, Combatant second) { return first.team.equalsIgnoreCase(second.team); }
    private static String defaultActionName(ActionKind kind) {
        if (kind == ActionKind.HEAL) return "Curar";
        if (kind == ActionKind.DEFEND) return "Defender";
        if (kind == ActionKind.WAIT) return "Esperar";
        return "Golpe";
    }
    private static Action defaultActionFor(Combatant combatant) {
        if (combatant.defaultAction == ActionKind.HEAL) return Action.heal("Curar", combatant.attack);
        if (combatant.defaultAction == ActionKind.DEFEND) return Action.defend("Defender");
        if (combatant.defaultAction == ActionKind.WAIT) return Action.waitAction();
        return Action.attack("Golpe", combatant.type, combatant.attack);
    }
    private static void appendLog(StringBuilder log, String line) {
        if (log.length() > 0) log.append('\n');
        log.append(line);
    }
}
