package app.farman.home

import android.content.Context
import app.farman.core.CommandHandler
import app.farman.core.HomeConfigStore
import app.farman.core.HomeController

/** Compares a spoken name with a list of names: index and score 0..1, best first, 1.0 = exact. */
internal typealias NameRanker = (query: String, names: List<String>) -> List<Pair<Int, Double>>

/** Air conditioner and other switchable devices, by infrared, Home Assistant or webhook. */
class HomeModule internal constructor(
    context: Context,
    rank: NameRanker,
    transmitter: IrTransmitter,
    cipher: TokenCipher,
    http: HttpClient,
    messageGapMs: Long,
) {
    constructor(context: Context, rank: (query: String, names: List<String>) -> List<Pair<Int, Double>>) : this(
        context, rank, ConsumerIrTransmitter(context), KeystoreTokenCipher(), HttpClient(), IR_MESSAGE_GAP_MS,
    )

    private val store = HomeStore(context, cipher)
    private val infrared = Infrared(transmitter, store, messageGapMs)

    val configStore: HomeConfigStore = store
    val controller: HomeController = DefaultHomeController(infrared, http)
    val handler: CommandHandler = HomeCommandHandler(store, infrared, http, DeviceFinder(rank))

    private companion object {
        /** Air conditioners ignore a message that follows too closely. */
        const val IR_MESSAGE_GAP_MS = 300L
    }
}
