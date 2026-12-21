// Triggered by on_hit on weapons like iron_shortsword
var bonus = 2.0;
if (ctx.args != null && ctx.args.bonus_damage != null) {
    bonus = ctx.args.bonus_damage;
}
damage(bonus);
message("&c⚔ 撕裂打击! &7额外造成 &f" + bonus + " &7点伤害");
sound("ENTITY_PLAYER_ATTACK_SWEEP", 0.7, 1.3);
