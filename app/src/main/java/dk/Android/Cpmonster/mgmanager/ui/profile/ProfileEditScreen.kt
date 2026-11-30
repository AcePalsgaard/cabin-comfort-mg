package dk.Android.Cpmonster.mgmanager.ui.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AirlineSeatReclineNormal
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.TireRepair
import androidx.compose.material.icons.rounded.Window
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dk.Android.Cpmonster.mgmanager.AppContainer
import dk.Android.Cpmonster.mgmanager.data.db.Profile
import dk.Android.Cpmonster.mgmanager.data.db.ProfileKind
import dk.Android.Cpmonster.mgmanager.data.profile.ActiveProfile
import dk.Android.Cpmonster.mgmanager.saic.CarFeatures
import dk.Android.Cpmonster.mgmanager.saic.SeatHeating
import dk.Android.Cpmonster.mgmanager.saic.Support
import dk.Android.Cpmonster.mgmanager.ui.components.CommandStatus
import dk.Android.Cpmonster.mgmanager.ui.components.CommandStatusIcon
import dk.Android.Cpmonster.mgmanager.ui.home.color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class ProfileEditViewModel(private val c: AppContainer, id: Long) : ViewModel() {
    private val _profile = MutableStateFlow<Profile?>(null)
    val profile: StateFlow<Profile?> = _profile

    /** Detected car features – limits temperature range and seat controls. */
    val car: StateFlow<CarFeatures> = c.vehicle.features
        .stateIn(viewModelScope, SharingStarted.Eagerly, CarFeatures(null))

    init {
        viewModelScope.launch { _profile.value = c.profiles.get(id) }
    }

    /** The user wants to try the steering wheel again on this car. */
    fun retrySteeringWheel() = viewModelScope.launch {
        c.vehicle.current()?.vin?.let { c.vehicle.memory.setSteeringWheelUnconfirmed(it, false) }
    }

    fun edit(f: (Profile) -> Profile) = _profile.update { it?.let(f) }

    fun save(done: () -> Unit) = viewModelScope.launch {
        val p = _profile.value ?: return@launch
        c.profiles.save(p.copy(name = p.name.trim().ifEmpty { if (p.kind == ProfileKind.COLD) "Warm up" else "Chill" }))
        // Re-apply if this profile is running, so the car follows the new settings.
        c.controller.update(p)
        done()
    }
}

@Composable
fun ProfileEditScreen(viewModel: ProfileEditViewModel, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val p by viewModel.profile.collectAsStateWithLifecycle()
    val car by viewModel.car.collectAsStateWithLifecycle()

    val profile = p ?: run {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val accent = profile.kind.color()
    val sliderColors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section(
            title = "Cabin",
            icon = {
                CommandStatusIcon(
                    icon = if (profile.kind == ProfileKind.COLD) Icons.Rounded.LocalFireDepartment else Icons.Rounded.AcUnit,
                    status = CommandStatus.OFF,
                )
            },
        ) {
            val temp = profile.targetTemp.coerceIn(car.minTemp, car.maxTemp)
            LabeledValue("Temperature", "${temp}°C")
            Slider(
                value = temp.toFloat(),
                onValueChange = { v -> viewModel.edit { it.copy(targetTemp = v.roundToInt()) } },
                valueRange = car.minTemp.toFloat()..car.maxTemp.toFloat(),
                steps = car.maxTemp - car.minTemp - 1,
                colors = sliderColors,
            )
            LabeledValue("Fan speed", "${profile.fanSpeed}")
            Slider(
                value = profile.fanSpeed.toFloat(),
                onValueChange = { v -> viewModel.edit { it.copy(fanSpeed = v.roundToInt()) } },
                valueRange = 1f..5f,
                steps = 3,
                colors = sliderColors,
            )
            if (profile.kind == ProfileKind.COLD) {
                SwitchRow("Front defrost", "Max fan on the windscreen", profile.frontDefrost) { on ->
                    viewModel.edit { it.copy(frontDefrost = on) }
                }
            }
        }

        if (profile.kind == ProfileKind.COLD) {
            Section(
                title = "Heating",
                icon = {
                    CommandStatusIcon(
                        icon = Icons.Rounded.LocalFireDepartment,
                        status = CommandStatus.OFF,
                    )
                },
            ) {
                when (car.seatHeating) {
                    SeatHeating.NONE -> Unit
                    SeatHeating.ON_OFF -> {
                        SwitchRow(
                            label = "Front left seat",
                            hint = null,
                            checked = profile.seatLeft > 0,
                            icon = { CommandStatusIcon(Icons.Rounded.AirlineSeatReclineNormal, CommandStatus.OFF) },
                        ) { on ->
                            viewModel.edit { it.copy(seatLeft = if (on) 1 else 0) }
                        }
                        SwitchRow(
                            label = "Front right seat",
                            hint = null,
                            checked = profile.seatRight > 0,
                            icon = { CommandStatusIcon(Icons.Rounded.AirlineSeatReclineNormal, CommandStatus.OFF) },
                        ) { on ->
                            viewModel.edit { it.copy(seatRight = if (on) 1 else 0) }
                        }
                        HorizontalDivider()
                    }
                    else -> {
                        SeatLevel(
                            label = "Front left seat",
                            level = profile.seatLeft,
                            icon = { CommandStatusIcon(Icons.Rounded.AirlineSeatReclineNormal, CommandStatus.OFF) },
                        ) { l -> viewModel.edit { it.copy(seatLeft = l) } }
                        SeatLevel(
                            label = "Front right seat",
                            level = profile.seatRight,
                            icon = { CommandStatusIcon(Icons.Rounded.AirlineSeatReclineNormal, CommandStatus.OFF) },
                        ) { l -> viewModel.edit { it.copy(seatRight = l) } }
                        HorizontalDivider()
                    }
                }
                SwitchRow(
                    label = "Steering wheel",
                    hint = when {
                        car.steeringWheelSilenced -> "Your car doesn't answer this command. Tap here to try again"
                        car.steeringWheelHeat == Support.NO -> "Your car reports it has no remote steering wheel heating"
                        car.steeringWheelHeat == Support.NOT_REPORTED -> "Your car doesn't report this. On some MG4s it does nothing"
                        else -> "Turns off by itself after ~10 min"
                    },
                    checked = profile.steeringWheel && car.hasSteeringWheelHeat,
                    icon = { CommandStatusIcon(Icons.Rounded.TireRepair, CommandStatus.OFF) },
                    enabled = car.hasSteeringWheelHeat,
                    onHintClick = if (car.steeringWheelSilenced) ({ viewModel.retrySteeringWheel() }) else null,
                ) { on -> viewModel.edit { it.copy(steeringWheel = on) } }
                SwitchRow(
                    label = "Rear window",
                    hint = null,
                    checked = profile.rearWindow,
                    icon = { CommandStatusIcon(Icons.Rounded.Window, CommandStatus.OFF) },
                ) { on -> viewModel.edit { it.copy(rearWindow = on) } }
            }
        }

        Section("Duration") {
            val runs = profile.runs.coerceIn(1, 4)
            LabeledValue("Runs", "${runs * ActiveProfile.RUN_MINUTES} min")
            Text(
                "The car stops the A/C after ${ActiveProfile.RUN_MINUTES} min. Each run restarts it. " +
                    "One minute before the last run ends you're asked whether to continue.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Choice(listOf("1", "2", "3", "4"), runs - 1) { i -> viewModel.edit { it.copy(runs = i + 1) } }
        }

        Section(
            title = "Plugged in",
            icon = { CommandStatusIcon(Icons.Rounded.EvStation, CommandStatus.OFF) },
        ) {
            SwitchRow(
                label = "Work around the charging problem",
                hint = "Some MG4s won't ${if (profile.kind == ProfileKind.COLD) "heat" else "cool"} while plugged in but not " +
                    "charging. If that happens, the app starts a charge first – raising the charge limit a step " +
                    "if the battery is full – and sets everything back when it's done.",
                checked = profile.chargeAssist,
                icon = { CommandStatusIcon(Icons.Rounded.EvStation, CommandStatus.OFF) },
            ) { on -> viewModel.edit { it.copy(chargeAssist = on) } }
        }

        Button(
            onClick = { viewModel.save(onDone) },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
        ) { Text("Save") }
    }
}

@Composable
private fun Section(
    title: String,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (icon != null) icon()
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun LabeledValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SwitchRow(
    label: String,
    hint: String?,
    checked: Boolean,
    icon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onHintClick: (() -> Unit)? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            val labelColor = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            Text(label, style = MaterialTheme.typography.bodyLarge, color = labelColor)
            hint?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (onHintClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = if (onHintClick != null) Modifier.clickable { onHintClick() } else Modifier,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeatLevel(
    label: String,
    level: Int,
    icon: (@Composable () -> Unit)? = null,
    onChange: (Int) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                icon()
                Spacer(Modifier.width(10.dp))
            }
            Text(label, style = MaterialTheme.typography.bodyLarge)
        }
        Choice(listOf("Off", "1", "2", "3"), level, onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choice(labels: List<String>, selected: Int, onChange: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, l ->
            SegmentedButton(
                selected = selected == i,
                onClick = { onChange(i) },
                shape = SegmentedButtonDefaults.itemShape(i, labels.size),
            ) { Text(l) }
        }
    }
}
