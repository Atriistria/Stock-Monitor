package com.atride.asm.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "personal_accounts")
data class PersonalAccountEntity(
    @PrimaryKey val id: String,
    val name: String,
    val cashBalance: Double,
    val initialCapital: Double,
    val commissionRate: Double,
    val minCommission: Double,
    val stampDutyRate: Double,
    val transferFeeRate: Double,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "personal_positions",
    primaryKeys = ["accountId", "symbol"]
)
data class PersonalPositionEntity(
    val accountId: String,
    val symbol: String,
    val secId: String,
    val stockName: String,
    val marketType: String,
    val quantity: Int,
    val availableQuantity: Int,
    val averageCost: Double,
    val lastBuyDate: String,
    val lastPriceCache: Double,
    val prevCloseCache: Double,
    val updatedAtEpochMs: Long
)

@Entity(
    tableName = "personal_trades",
    indices = [Index(value = ["accountId", "createdAtEpochMs"])]
)
data class PersonalTradeEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val symbol: String,
    val stockName: String,
    val side: String,
    val quantity: Int,
    val price: Double,
    val fee: Double,
    val realizedPnl: Double,
    val note: String,
    val tradeDate: String,
    val createdAtEpochMs: Long
)
