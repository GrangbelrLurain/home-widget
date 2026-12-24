package com.deletehorizon.homewidget.pure

/**
 * Korean messages for PackageInstaller session outcomes. The status numbers
 * mirror `android.content.pm.PackageInstaller` constants so this stays pure.
 */
object InstallStatusMessages {

    const val STATUS_SUCCESS = 0
    const val STATUS_PENDING_USER_ACTION = -1
    const val STATUS_FAILURE = 1
    const val STATUS_FAILURE_BLOCKED = 2
    const val STATUS_FAILURE_ABORTED = 3
    const val STATUS_FAILURE_INVALID = 4
    const val STATUS_FAILURE_CONFLICT = 5
    const val STATUS_FAILURE_STORAGE = 6
    const val STATUS_FAILURE_INCOMPATIBLE = 7
    const val STATUS_FAILURE_TIMEOUT = 8

    fun messageFor(status: Int): String = when (status) {
        STATUS_FAILURE_ABORTED -> "설치가 취소되었습니다."
        STATUS_FAILURE_BLOCKED -> "설치가 차단되었습니다."
        STATUS_FAILURE_CONFLICT -> "이미 설치된 앱과 충돌합니다."
        STATUS_FAILURE_INCOMPATIBLE -> "이 버전은 설치할 수 없습니다."
        STATUS_FAILURE_INVALID -> "설치 파일을 확인할 수 없습니다."
        STATUS_FAILURE_STORAGE -> "저장 공간이 부족합니다."
        STATUS_FAILURE_TIMEOUT -> "설치 시간이 초과되었습니다."
        else -> "설치에 실패했습니다."
    }
}
