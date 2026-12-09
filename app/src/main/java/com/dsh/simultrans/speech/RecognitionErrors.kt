package com.dsh.simultrans.speech

import android.speech.SpeechRecognizer

/** 语音识别错误码的语义化封装。 */
object RecognitionErrors {

    /** 这些错误只是「这一句没说清」，连续同传时可以自动重听。 */
    fun isRecoverable(code: Int): Boolean = code == SpeechRecognizer.ERROR_NO_MATCH ||
        code == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
        code == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
        code == SpeechRecognizer.ERROR_CLIENT

    fun message(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "录音出错"
        SpeechRecognizer.ERROR_CLIENT -> "识别客户端出错"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "没有麦克风权限"
        SpeechRecognizer.ERROR_NETWORK -> "识别服务网络异常"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "识别服务网络超时"
        SpeechRecognizer.ERROR_NO_MATCH -> "没听清，再说一次"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "识别服务忙，稍后再试"
        SpeechRecognizer.ERROR_SERVER -> "识别服务器出错"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没有检测到说话"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "识别请求过于频繁"
        11 -> "识别服务已断开"
        12 -> "识别引擎不支持该语言"
        13 -> "该语言的语音包未安装"
        14 -> "无法检查语言支持"
        else -> "识别失败（代码 $code）"
    }
}
