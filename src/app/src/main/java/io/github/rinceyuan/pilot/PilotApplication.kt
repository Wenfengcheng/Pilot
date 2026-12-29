package io.github.rinceyuan.pilot

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import io.github.rinceyuan.pilot.ui.MainViewModel

class PilotApplication : Application(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()

    /**
     * The one [MainViewModel] of the process. It is scoped to the process rather than to MainActivity so the band
     * link (and the live chat it drives) survives the activity being swiped away; BandLinkService keeps the process.
     * [fromBackground]: created without any activity (boot, service restart), so it starts as backgrounded.
     */
    fun mainViewModel(fromBackground: Boolean = false): MainViewModel {
        val created = !vmCreated
        vmCreated = true
        val vm = ViewModelProvider(this, ViewModelProvider.AndroidViewModelFactory.getInstance(this))[MainViewModel::class.java]
        if (created && fromBackground) vm.onAppBackgrounded()
        return vm
    }

    private var vmCreated = false
}
