package com.swayamn72.velocity.rides

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.Address
import com.swayamn72.velocity.app.NewCostForm
import com.swayamn72.velocity.core.ApiClient
import com.swayamn72.velocity.core.Loader
import com.swayamn72.velocity.core.Loading
import com.swayamn72.velocity.core.Session
import com.swayamn72.velocity.design.Ask
import com.swayamn72.velocity.design.ErrorCard
import com.swayamn72.velocity.design.Field
import com.swayamn72.velocity.design.FormPage
import com.swayamn72.velocity.design.Go
import com.swayamn72.velocity.design.GoButton
import com.swayamn72.velocity.design.Helmet
import com.swayamn72.velocity.design.ItemRow
import com.swayamn72.velocity.design.Named
import com.swayamn72.velocity.design.Note
import com.swayamn72.velocity.design.Page
import com.swayamn72.velocity.design.Question
import com.swayamn72.velocity.design.RoundButton
import com.swayamn72.velocity.design.SectionTitle
import com.swayamn72.velocity.design.SwitchRow
import com.swayamn72.velocity.design.Theme
import com.swayamn72.velocity.design.Type
import com.swayamn72.velocity.design.Waiting
import com.swayamn72.velocity.design.box
import com.swayamn72.velocity.design.format
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlinx.serialization.Serializable

/** What the ride cost. All amounts are in paise, so they are exact. */
@Serializable
data class Costs(
    val total: Int,
    val expenses: List<Expense>,
    /** What still has to be paid so that everyone is even. */
    val payments: List<Payment>,
) {
    /** What this rider still gets, or has to pay when it is below zero. */
    fun balance(rider: String?): Int = payments.sumOf {
        (if (it.to == rider) it.amount else 0) - (if (it.from == rider) it.amount else 0)
    }

    @Serializable
    data class Expense(
        val id: String,
        val title: String,
        val amount: Int,
        val paidBy: String,
        val paidByName: String? = null,
        val splitBetween: List<String>,
    )

    @Serializable
    data class Payment(
        val from: String,
        val fromName: String? = null,
        val to: String,
        val toName: String? = null,
        val amount: Int,
    )
}

@Serializable
data class NewCost(val title: String, val amount: Int, val splitBetween: List<String>)

object Rupees {
    private val amount = Regex("[0-9]{1,7}(\\.[0-9]{1,2})?")

    fun text(paise: Int): String = NumberFormat.getCurrencyInstance(Locale.getDefault())
        .apply { currency = Currency.getInstance("INR") }
        .format(BigDecimal(paise).movePointLeft(2))

    /** Paise from what the rider typed. Empty if it isn't an amount we can use. */
    fun paise(text: String): Int? {
        val digits = text.replace(",", "").trim()
        if (!amount.matches(digits)) return null
        return BigDecimal(digits).movePointRight(2).toInt().takeIf { it in 1..100_000_000 }
    }
}

suspend fun ApiClient.costs(ride: String): Costs = get("/rides/$ride/expenses")

suspend fun ApiClient.addCost(cost: NewCost, ride: String): Costs =
    send("POST", "/rides/$ride/expenses", cost)

suspend fun ApiClient.removeCost(id: String, ride: String): Costs =
    decode(request("DELETE", "/rides/$ride/expenses/$id"))

class CostsViewModel(private val session: Session, private val ride: String) : Loader() {
    var costs by mutableStateOf<Costs?>(null)
        private set
    private var hostId by mutableStateOf<String?>(null)

    fun load() = start {
        costs = session.api.costs(ride)
        if (hostId == null) hostId = session.api.ride(ride).hostId
    }

    suspend fun remove(cost: Costs.Expense) {
        costs = session.api.removeCost(cost.id, ride)
    }

    fun canRemove(cost: Costs.Expense): Boolean {
        val me = session.profile?.id
        return cost.paidBy == me || hostId == me
    }
}

/** Who paid what, and who owes whom. Velocity doesn't move any money. */
@Composable
fun CostsScreen(session: Session, ride: String, open: (Address) -> Unit, onBack: () -> Unit) {
    val model = viewModel { CostsViewModel(session, ride) }
    // Also after adding a cost on the next page.
    LifecycleResumeEffect(Unit) {
        model.load()
        onPauseOrDispose {}
    }
    ErrorCard(model.error) { model.error = null }
    var question by remember { mutableStateOf<Question?>(null) }
    Ask(question) { question = null }
    val me = session.profile?.id
    val costs = model.costs
    Page(
        "Split the costs", onBack,
        isRefreshing = model.isRefreshing, onRefresh = model::load,
        footer = { GoButton("Add what you paid", { open(NewCostForm(ride)) }) },
    ) {
        if (costs == null) {
            if (model.isLoading) item { Waiting() }
            return@Page
        }
        item { Balance(costs.balance(me), costs.total) }
        if (costs.payments.isNotEmpty()) {
            item { SectionTitle("To get even") }
            items(costs.payments) { payment ->
                ItemRow(
                    payment.sentence(me),
                    Modifier.box().semantics(mergeDescendants = true) {},
                    start = { Helmet(payment.from, size = 40.dp) },
                ) { Amount(payment.amount) }
            }
            item {
                Note(
                    "Pay each other the way you like, such as with UPI. Velocity only does the "
                        + "maths.",
                )
            }
        }
        if (costs.expenses.isNotEmpty()) item { SectionTitle("Costs") }
        items(costs.expenses, key = { it.id }) { cost ->
            val payer = if (cost.paidBy == me) "You" else cost.paidByName ?: "Deleted rider"
            ItemRow(
                cost.title, Modifier.box(),
                "$payer paid, split between ${cost.splitBetween.size}",
            ) {
                Amount(cost.amount)
                if (model.canRemove(cost)) {
                    RoundButton(
                        R.drawable.ic_trash_2, "Remove ${cost.title}",
                        {
                            question = Question(
                                "Remove ${cost.title}?", Rupees.text(cost.amount),
                                listOf(
                                    Question.Choice("Remove", kind = Go.Main) {
                                        model.remove(cost)
                                    },
                                ),
                            )
                        },
                        size = 44.dp,
                    )
                }
            }
        }
    }
}

private fun Costs.Payment.sentence(me: String?): String {
    val payee = if (to == me) "you" else toName ?: "Deleted rider"
    return if (from == me) "You pay $payee" else "${fromName ?: "Deleted rider"} pays $payee"
}

/** Sora has no ₹, and two fonts in one number look wrong. */
@Composable
private fun Amount(paise: Int) {
    Text(Rupees.text(paise), style = Type.strong.copy(fontFamily = FontFamily.Default))
}

@Composable
private fun Balance(mine: Int, total: Int) {
    CompositionLocalProvider(LocalContentColor provides Theme.colours.onGradient) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(Theme.colours.gradient, RoundedCornerShape(30.dp))
                .padding(18.dp)
                .semantics(mergeDescendants = true) {},
        ) {
            Text(
                when {
                    mine > 0 -> "You get back"
                    mine < 0 -> "You pay"
                    else -> "You're even"
                },
                style = Type.strong,
            )
            Text(
                Rupees.text(abs(mine)),
                style = Type.huge.copy(
                    fontFamily = FontFamily.Default, fontSize = 44.sp, letterSpacing = 0.sp,
                ),
                maxLines = 1,
            )
            Text(
                "${Rupees.text(total)} spent in total",
                style = Type.small.copy(fontFamily = FontFamily.Default),
            )
        }
    }
}

@Composable
fun NewCostScreen(session: Session, ride: String, onClose: () -> Unit) {
    val model = viewModel { Loading { session.api.ride(ride) } }
    LaunchedEffect(Unit) { model.load() }
    ErrorCard(model.error) { model.error = null }
    val members = model.result?.details?.members.orEmpty()
    var title by rememberSaveable { mutableStateOf("") }
    var amount by rememberSaveable { mutableStateOf("") }
    // Everyone shares the cost at first.
    var leftOut by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val sharing = members.map { it.userId } - leftOut.toSet()
    val paise = Rupees.paise(amount)
    FormPage(
        "Add a cost", onClose,
        canSave = title.isNotBlank() && paise != null && sharing.isNotEmpty(),
        save = {
            if (paise != null) session.api.addCost(NewCost(title.trim(), paise, sharing), ride)
        },
    ) {
        Named("What for") { Field(title, { title = it }, "Such as breakfast") }
        Named("Rupees") {
            Field(
                amount, { amount = it }, "0", limit = 12,
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        SectionTitle("Split between")
        if (members.isEmpty() && model.isLoading) Waiting()
        members.forEach { member ->
            val isIn = member.userId !in leftOut
            Column(Modifier.box(padding = 8.dp)) {
                SwitchRow(
                    member.displayName, isIn,
                    { leftOut = if (it) leftOut - member.userId else leftOut + member.userId },
                )
            }
        }
    }
}
