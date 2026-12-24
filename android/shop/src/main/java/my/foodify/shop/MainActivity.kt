package my.foodify.shop

import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.setContent
import my.foodify.core.*
import my.foodify.core.R as Core

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FoodifyTheme { Welcome(Core.drawable.shop_open,"Foodify Shop","Ringing orders and your kitchen board are coming next.") } }
    }
}
