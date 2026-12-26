package com.company.erp.modules.workflow.domain;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The 17 KPIs and 12 SLAs of KPI-SLA-01 V1.0 with their trial targets. {@code role}: whose work it measures; null is the whole team
 * (KPI) or everybody (SLA). {@code automatic}: calculated from the workflow; the others need data the ERP does not have.
 */
public enum Metric {

    K01_01(null, Unit.PERCENT, Direction.MIN, "0.95", true), K01_02(null, Unit.PERCENT, Direction.TRACK, null, true),
    K01_03(null, Unit.PERCENT, Direction.TRACK, null, true), K02_01(RoleCode.CT, Unit.PERCENT, Direction.MIN, "0.95", true),
    K02_02(RoleCode.CT, Unit.PERCENT, Direction.MIN, "0.9", true), K02_03(RoleCode.CT, Unit.PER_DAY, Direction.MIN, "1", false),
    K03_01(RoleCode.DES, Unit.PER_DAY, Direction.MIN, "5", false), K03_02(RoleCode.DES, Unit.PERCENT, Direction.MIN, "0.9", true),
    K04_01(RoleCode.VE, Unit.PER_DAY, Direction.MIN, "2", false), K04_02(RoleCode.VE, Unit.PERCENT, Direction.MIN, "0.95", true),
    K05_01(RoleCode.WEB, Unit.PER_DAY, Direction.MIN, "2", true), K05_02(RoleCode.WEB, Unit.COUNT, Direction.MAX, "0", true),
    K05_03(RoleCode.WEB, Unit.PERCENT, Direction.MIN, "1", false), K06_01(RoleCode.ADS, Unit.PERCENT, Direction.MIN, "1", false),
    K06_02(RoleCode.ADS, Unit.PERCENT, Direction.MIN, "1", false), K06_03(RoleCode.ADS, Unit.OTHER, Direction.TRACK, null, false),
    K06_04(RoleCode.ADS, Unit.OTHER, Direction.TRACK, null, false),

    S00_01(null, Unit.HOURS, Direction.MAX, "2", true), S01_01(RoleCode.QL, Unit.HOURS, Direction.MAX, "4", true),
    S02_01(RoleCode.CT, Unit.HOURS, Direction.MAX, "4", false), S02_02(RoleCode.CT, Unit.DAYS, Direction.MAX, "1", true),
    S02_03(RoleCode.CT, Unit.HOURS, Direction.MAX, "4", true), S03_01(RoleCode.DES, Unit.DAYS, Direction.MAX, "1", true),
    S04_01(RoleCode.VE, Unit.DAYS, Direction.MAX, "2", true), S05_01(RoleCode.WEB, Unit.DAYS, Direction.MAX, "1", true),
    S05_02(RoleCode.WEB, Unit.DAYS, Direction.MAX, "2", false), S05_03(RoleCode.WEB, Unit.MINUTES, Direction.MAX, "30", false),
    S06_01(RoleCode.ADS, Unit.HOURS, Direction.MAX, "4", true), S06_02(RoleCode.ADS, Unit.OTHER, Direction.TRACK, null, false);

    /** HOURS and MINUTES are working time, DAYS working days. */
    public enum Unit {
        PERCENT, PER_DAY, COUNT, HOURS, DAYS, MINUTES, OTHER
    }

    /** MIN: at least the target, MAX: at most, TRACK: no target. */
    public enum Direction {
        MIN, MAX, TRACK
    }

    private final RoleCode role;
    private final Unit unit;
    private final Direction direction;
    private final BigDecimal trialTarget;
    private final boolean automatic;

    Metric(RoleCode role, Unit unit, Direction direction, String trialTarget, boolean automatic) {
        this.role = role;
        this.unit = unit;
        this.direction = direction;
        this.trialTarget = trialTarget == null ? null : new BigDecimal(trialTarget);
        this.automatic = automatic;
    }

    /** As in the sheet, e.g. K01-01. */
    public String code() {
        return name().replace('_', '-');
    }

    public static Optional<Metric> of(String code) {
        return Stream.of(values()).filter(m -> m.code().equals(code)).findFirst();
    }

    public boolean sla() {
        return name().startsWith("S");
    }

    /** One value for the whole team instead of one per person. */
    public boolean team() {
        return !sla() && role == null;
    }

    /** Who is told when work waits longer than this SLA, besides the person who has to act. */
    public Escalation escalation() {
        return this == S01_01 ? Escalation.DIRECTOR : Escalation.LEADER;
    }

    public MetricStatus trialStatus() {
        return this == K02_01 || this == K05_02 || this == S01_01 ? MetricStatus.MEASURING : MetricStatus.PROPOSED;
    }

    public boolean meets(double value, BigDecimal target) {
        return direction == Direction.MIN ? value >= target.doubleValue() : value <= target.doubleValue();
    }

    public RoleCode role() { return role; }
    public Unit unit() { return unit; }
    public Direction direction() { return direction; }
    public BigDecimal trialTarget() { return trialTarget; }
    public boolean automatic() { return automatic; }
}
