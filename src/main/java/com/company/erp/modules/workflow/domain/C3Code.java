package com.company.erp.modules.workflow.domain;

import java.util.function.Function;

/** The 19 Go-Live items (F27 tab 05) and the department that confirms each; X2 belongs to an approver. */
public enum C3Code {
    M1(Department.CNT), M2(Department.CNT), M3(Department.CNT),
    I1(Department.IMV), I2(Department.IMV), I3(Department.IMV), I4(Department.IMV),
    W1(Department.WEB), W2(Department.WEB), W3(Department.WEB), W4(Department.WEB), W5(Department.WEB), W6(Department.WEB),
    A1(Department.ADS), A2(Department.ADS), A3(Department.ADS), A4(Department.ADS),
    X1(Department.FUL), X2(null);

    private final Department department;

    C3Code(Department department) {
        this.department = department;
    }

    /** Null: only an approver. */
    public Department department() {
        return department;
    }

    /** Personalisation and discounts may not exist for a product. */
    public boolean mayBeNa() {
        return this == W2 || this == W4;
    }

    /** M1–W4: enough to publish. Checkout, tracking, ads and fulfillment are needed for ads. */
    public boolean neededToPublish() {
        return ordinal() <= W4.ordinal();
    }

    public static boolean complete(Function<C3Code, C3Status> status, boolean ads) {
        for (C3Code c : values()) {
            C3Status s = status.apply(c);
            if ((ads || c.neededToPublish()) && s != C3Status.PASS && !(s == C3Status.NA && c.mayBeNa())) return false;
        }
        return true;
    }
}
