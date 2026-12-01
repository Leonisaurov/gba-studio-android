package studio.gba.core;

import java.util.HashMap;
import java.util.Map;

/** Resolución determinista de combate por turnos para RPG de criaturas y otros juegos. */
public final class TurnBattleEngine {
    public static final class Combatant {
        private final String name;
        private final String type;
        private final int maxHp;
        private final int attack;
        private final int defense;
        private final int speed;
        private int hp;

        public Combatant(String name, String type, int hp, int attack, int defense, int speed) {
            this.name = name == null || name.isEmpty() ? "Luchador" : name;
            this.type = type == null ? "" : type;
            this.maxHp = Math.max(1, hp);
            this.hp = this.maxHp;
            this.attack = Math.max(1, attack);
            this.defense = Math.max(1, defense);
            this.speed = Math.max(0, speed);
        }
        public String getName() { return name; }
        public String getType() { return type; }
        public int getMaxHp() { return maxHp; }
        public int getHp() { return hp; }
        public int getAttack() { return attack; }
        public int getDefense() { return defense; }
        public int getSpeed() { return speed; }
        public boolean isFainted() { return hp <= 0; }
        private void damage(int amount) { hp = Math.max(0, hp - amount); }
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

    private final Map<String, Double> typeChart = new HashMap<>();

    public void setEffectiveness(String attackType, String defenderType, double multiplier) {
        if (attackType == null || defenderType == null || multiplier < 0) throw new IllegalArgumentException("Tipo y multiplicador deben ser válidos.");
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

    private String key(String attackType, String defenseType) { return attackType.toLowerCase() + "|" + defenseType.toLowerCase(); }
}
