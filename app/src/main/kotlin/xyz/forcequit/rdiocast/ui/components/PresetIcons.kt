package xyz.forcequit.rdiocast.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.LocalPolice
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Storm
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Waves
import androidx.compose.ui.graphics.vector.ImageVector

/** An icon a preset can have. [id] is what gets saved, so it must not change. */
class PresetIcon(val id: String, val description: String, val image: ImageVector)

val PresetIcons: List<PresetIcon> = listOf(
    PresetIcon("fire", "Fire", Icons.Default.LocalFireDepartment),
    PresetIcon("police", "Police", Icons.Default.LocalPolice),
    PresetIcon("medical", "Medical", Icons.Default.MedicalServices),
    PresetIcon("plane", "Plane", Icons.Default.Flight),
    PresetIcon("boat", "Boat", Icons.Default.DirectionsBoat),
    PresetIcon("bus", "Bus", Icons.Default.DirectionsBus),
    PresetIcon("train", "Train", Icons.Default.Train),
    PresetIcon("truck", "Truck", Icons.Default.LocalShipping),
    PresetIcon("tree", "Tree", Icons.Default.Park),
    PresetIcon("water", "Water", Icons.Default.Waves),
    PresetIcon("storm", "Storm", Icons.Default.Storm),
    PresetIcon("radio", "Radio tower", Icons.Default.CellTower),
    PresetIcon("people", "People", Icons.Default.Groups),
    PresetIcon("star", "Star", Icons.Default.Star),
)

fun presetIcon(id: String?): ImageVector? = PresetIcons.firstOrNull { it.id == id }?.image
