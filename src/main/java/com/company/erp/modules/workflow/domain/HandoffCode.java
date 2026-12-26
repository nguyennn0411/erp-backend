package com.company.erp.modules.workflow.domain;

import static com.company.erp.modules.workflow.domain.Department.ADS;
import static com.company.erp.modules.workflow.domain.Department.CNT;
import static com.company.erp.modules.workflow.domain.Department.FUL;
import static com.company.erp.modules.workflow.domain.Department.IMV;
import static com.company.erp.modules.workflow.domain.Department.RND;
import static com.company.erp.modules.workflow.domain.Department.WEB;

import java.util.List;
import java.util.stream.Stream;

/** The hand-offs between departments (SYS-05 matrix): who may hand what to whom. */
public enum HandoffCode {
    H01(RND, CNT), H02(RND, IMV), H03(RND, WEB), H04(RND, ADS), H05(CNT, IMV), H06(IMV, WEB), H07(IMV, ADS), H08(CNT, WEB), H09(CNT, ADS),
    H10(WEB, ADS), H11(WEB, FUL), H12(ADS, CNT, IMV, WEB, RND, FUL);

    private final Department from;
    private final List<Department> to;

    HandoffCode(Department from, Department... to) {
        this.from = from;
        this.to = List.of(to);
    }

    public boolean connects(Department sender, Department receiver) {
        return from == sender && to.contains(receiver);
    }

    public static boolean existsFrom(Department sender) {
        return Stream.of(values()).anyMatch(c -> c.from == sender);
    }
}
