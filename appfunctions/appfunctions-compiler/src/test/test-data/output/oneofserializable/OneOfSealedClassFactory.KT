package com.testdata.oneofserializable

import androidx.`annotation`.RequiresApi
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.AppFunctionDataSpec
import androidx.appfunctions.`internal`.AppFunctionSerializableFactory
import java.lang.IllegalArgumentException
import javax.`annotation`.processing.Generated

@RequiresApi(33)
@Generated("androidx.appfunctions.compiler.AppFunctionCompiler")
public class OneOfSealedClassFactory : AppFunctionSerializableFactory<OneOfSealedClass> {
  override fun fromAppFunctionData(appFunctionData: AppFunctionData): OneOfSealedClass = when(appFunctionData.qualifiedName) {
    OneOfSealedClass.ASubclass::class.java.name ->  {
      val oneOfSealedClassASubclassFactory = OneOfSealedClass_ASubclassFactory()
      oneOfSealedClassASubclassFactory.fromAppFunctionData(appFunctionData)}
    OneOfSealedClass.BSubclass::class.java.name ->  {
      val oneOfSealedClassBSubclassFactory = OneOfSealedClass_BSubclassFactory()
      oneOfSealedClassBSubclassFactory.fromAppFunctionData(appFunctionData)}
    else -> throw IllegalArgumentException("""Unknown qualifiedName: ${appFunctionData.qualifiedName}""")
  }

  override fun toAppFunctionData(spec: AppFunctionDataSpec?, appFunctionSerializable: OneOfSealedClass): AppFunctionData = when(appFunctionSerializable) {
    is OneOfSealedClass.ASubclass ->  {
      val oneOfSealedClassASubclassFactory = OneOfSealedClass_ASubclassFactory()
      oneOfSealedClassASubclassFactory.toAppFunctionData(
        spec,
        appFunctionSerializable)
    }
    is OneOfSealedClass.BSubclass ->  {
      val oneOfSealedClassBSubclassFactory = OneOfSealedClass_BSubclassFactory()
      oneOfSealedClassBSubclassFactory.toAppFunctionData(
        spec,
        appFunctionSerializable)
    }
  }
}
