package my.foodify.rider

import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.setContent
import my.foodify.core.*
import my.foodify.core.R as Core

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FoodifyTheme { Welcome(Core.drawable.rider_waiting,"Foodify Rider","Going online and delivery offers are coming next.") } }
    }
}
