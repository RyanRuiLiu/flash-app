package com.ryanliu.flash.penguinlife.washer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.ryanliu.flash.R
import com.ryanliu.flash.penguinlife.data.washer.PenguinLifeWasherDevices
import com.ryanliu.flash.ui.component.FlashElevatedCard
import com.ryanliu.flash.ui.theme.Tokens

/** 首页洗衣机卡：三台预设设备格，点击进选程序页。 */
@Composable
fun PenguinLifeWasherCard(
    modifier: Modifier = Modifier,
    onOpenDevice: (goodsId: String, deviceName: String) -> Unit,
) {
    FlashElevatedCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(Tokens.SpacingLarge),
            horizontalArrangement = Arrangement.spacedBy(Tokens.QuickGridSpacing),
        ) {
            PenguinLifeWasherDevices.ALL.forEach { device ->
                Column(
                    modifier =
                        Modifier
                            .weight(1f)
                            .clickable { onOpenDevice(device.goodsId, device.name) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_device_water_drop),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
