"""Synthetic numerical tests only; never create a production dataset or model artifact."""
import tempfile
import unittest
from pathlib import Path
import numpy as np
from train import init, forward, loss_grad, train, export, prediction_metrics, historical_baseline, provider_coverage, metrics_by_provider, PROVIDER_COLUMNS
from schema import OUTPUTS

class TrainingTests(unittest.TestCase):
    def fixture(self):
        rng=np.random.default_rng(123)
        x=rng.random((128,64),dtype=np.float32)
        y=np.stack([(x[:,i]>.5).astype(np.float32) if o["activation"]=="sigmoid"
                    else x[:,i]*.1 for i,o in enumerate(OUTPUTS)],axis=1)
        m=np.ones_like(y)
        m[::5,2]=0
        return x,y,m

    def test_trainable_count_fp32_and_gradient(self):
        x,y,m=self.fixture()
        p=init(17)
        self.assertEqual(sum(a.size for a in p),19288)
        self.assertEqual(sum(a.nbytes for a in p),77152)
        self.assertTrue(all(a.dtype==np.float32 for a in p))
        _,grad=loss_grad(p,x,y,m)
        i=5;j=0;delta=.001
        p[i][j]+=delta
        plus=loss_grad(p,x,y,m,False)
        p[i][j]-=2*delta
        minus=loss_grad(p,x,y,m,False)
        self.assertAlmostEqual(float(grad[i][j]),(plus-minus)/(2*delta),delta=.001)

    def test_fine_tuning_does_not_mutate_the_initial_checkpoint(self):
        x, y, m = self.fixture()
        initial = init(17)
        reference = [a.copy() for a in initial]
        trained, _ = train(17, (x[:96], y[:96], m[:96]), (x[96:], y[96:], m[96:]),
                           max_epochs=2, patience=2, initial=initial)
        self.assertTrue(all(np.array_equal(a, b) for a, b in zip(initial, reference)))
        self.assertTrue(any(not np.array_equal(a, b) for a, b in zip(trained, reference)))

    def test_provider_coverage_and_attribution(self):
        x,y,m=self.fixture()
        cols=[i for i,_ in PROVIDER_COLUMNS]
        x[:,cols]=0
        x[::2,cols[0]]=1
        x[1::2,cols[1]]=1
        data={s:(x.copy(),y.copy(),m.copy()) for s in ("train","validation","test")}
        report=provider_coverage(data)
        self.assertEqual(len(report["test"]),2)
        self.assertEqual(sum(v["attempts"] for v in report["test"].values()),128)
        self.assertEqual(len(metrics_by_provider(x,y,m,{"candidate":y})),2)
        data["test"][0][0,cols[1]]=1
        with self.assertRaises(ValueError): provider_coverage(data)
        data["test"][0][:,cols]=0
        data["test"][0][:,cols[0]]=1
        with self.assertRaises(ValueError): provider_coverage(data)

    def test_three_seed_training_and_onnx_parity(self):
        x,y,m=self.fixture()
        tr=(x[:96],y[:96],m[:96])
        va=(x[96:],y[96:],m[96:])
        for seed in (17,41,97):
            initial=loss_grad(init(seed),*va,False)
            p,report=train(seed,tr,va,max_epochs=15,patience=10)
            self.assertLess(report["validation_loss"],initial)
            self.assertTrue(all(a.dtype==np.float32 for a in p))
            with tempfile.TemporaryDirectory() as d:
                error=export(p,Path(d)/"synthetic-test-only.onnx",va[0])
                self.assertLess(error,1e-5)
            metrics=prediction_metrics(forward(p,va[0])[-1],va[1],va[2])
            self.assertEqual(len(metrics),8)
            self.assertEqual(historical_baseline(va[0],tr).shape,(32,8))

if __name__=="__main__":unittest.main()
