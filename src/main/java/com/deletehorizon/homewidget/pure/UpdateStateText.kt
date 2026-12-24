package com.deletehorizon.homewidget.pure

/**
 * State line shown in the "앱 업데이트" settings section. A failed check is
 * only surfaced after a manual check; background failures keep the last
 * known result ([availableVersion]) instead of shouting.
 */
object UpdateStateText {

    fun resolve(
        availableVersion: String?,
        manualCheckFailed: Boolean,
        hasCheckedSuccessfully: Boolean,
    ): String = when {
        !availableVersion.isNullOrBlank() -> "새 버전 $availableVersion 사용 가능"
        manualCheckFailed -> "확인하지 못했습니다"
        hasCheckedSuccessfully -> "최신 버전을 사용 중입니다"
        else -> "아직 확인하지 않았습니다"
    }
}
