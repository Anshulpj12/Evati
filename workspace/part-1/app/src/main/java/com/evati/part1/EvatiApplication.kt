package com.evati.part1

import android.app.Application
import com.evati.part1.auth.AuthRepository
import com.evati.part1.auth.FirebaseAuthRepository
import com.evati.part1.dashboard.DriverRepository
import com.evati.part1.dashboard.FirebaseDriverRepository
import com.evati.part1.history.EvatiLocalDatabase
import com.evati.part1.history.HybridJourneyRepository
import com.evati.part1.history.JourneyRepository

class EvatiApplication : Application() {

    lateinit var authRepository: AuthRepository
        private set

    lateinit var driverRepository: DriverRepository
        private set

    lateinit var journeyRepository: JourneyRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val database = EvatiLocalDatabase.getInstance(this)
        authRepository = FirebaseAuthRepository(this)
        driverRepository = FirebaseDriverRepository(this)
        journeyRepository = HybridJourneyRepository(this, database.journeyDao())
    }
}
