package com.mapoker.application.table;

/** 保存済みのゲームを卓として扱う範囲を決める。 */
public interface TableResolutionPolicy {

    /** 卓の作成 API で登録した卓だけを卓として扱う場合は {@code true}。 */
    boolean registeredTablesOnly();
}
