package com.fullselfbrowsing.phone.act

interface GestureSink {
    fun click()
    fun longClick()
    fun tapCentre()
    fun setText(text: String): Boolean
    fun imeCommit(text: String)
    fun editorAction()
    fun enterKey()
    fun focus()
    fun setSelection(start: Int, end: Int)
    fun scroll(forward: Boolean)
    fun globalBack()
    fun cancelInFlight()
}
